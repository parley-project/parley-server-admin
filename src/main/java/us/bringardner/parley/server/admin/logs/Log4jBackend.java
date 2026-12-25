/**
 * Copyright 1998-2026 Tony Bringardner
 *
 *   Licensed under the Apache License, Version 2.0 (the "License");
 *   you may not use this file except in compliance with the License.
 *   You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 *   Unless required by applicable law or agreed to in writing, software
 *   distributed under the License is distributed on an "AS IS" BASIS,
 *   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *   See the License for the specific language governing permissions and
 *   limitations under the License.
 *
 *	@author Tony Bringardner
 */
package us.bringardner.parley.server.admin.logs;

import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Marker;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.appender.FileAppender;
import org.apache.logging.log4j.core.appender.RollingFileAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.filter.AbstractFilter;
import org.apache.logging.log4j.message.Message;

/**
 * {@link LogBackend} for Log4j 2: an appender on the root logger and a filter for the whole configuration, both added
 * again when the configuration is read again. A logger that is set not to add to the root's appenders is not seen.
 */
public class Log4jBackend implements LogBackend {

	private static final String NAME = "parley-server-admin";

	private LoggerContext context;
	private Sink sink;
	private ServerLevels levels;
	private PropertyChangeListener listener;
	private Configuration configured;
	private AbstractAppender appender;
	private AbstractFilter filter;

	@Override
	public String toolName() {
		return "Log4j";
	}

	@Override
	public void attach(Sink to, ServerLevels chosen) {
		sink = to;
		levels = chosen;
		context = (LoggerContext) LogManager.getContext(false);
		listener = e -> add();
		add();
		context.addPropertyChangeListener(listener);
	}

	private synchronized void add() {
		Configuration c = context.getConfiguration();
		if (c == configured) {
			return;
		}
		configured = c;
		appender = new AbstractAppender(NAME, null, null, true, Property.EMPTY_ARRAY) {
			@Override
			public void append(LogEvent e) {
				sink.line(e.getTimeMillis(), system(e.getLevel()), e.getLoggerName(), e.getThreadName(), e.getMessage().getFormattedMessage(),
						e.getThrown());
			}
		};
		appender.start();
		filter = new ByServer();
		filter.start();
		c.addAppender(appender);
		c.getRootLogger().addAppender(appender, null, null);
		c.addFilter(filter);
		context.updateLoggers();
	}

	/** Log4j asks a filter in many forms; each form that carries a message comes here */
	private class ByServer extends AbstractFilter {
		private Result by(Level level, String message) {
			if (level == null) {
				return Result.NEUTRAL;
			}
			if (message == null) {
				return levels.mightWrite(system(level)) ? Result.ACCEPT : Result.NEUTRAL;
			}
			Boolean write = levels.decide(system(level), Thread.currentThread().getName(), message);
			return write == null ? Result.NEUTRAL : write ? Result.ACCEPT : Result.DENY;
		}

		@Override
		public Result filter(LogEvent e) {
			// already decided where the line was made
			return Result.NEUTRAL;
		}

		@Override
		public Result filter(Logger l, Level level, Marker m, Message message, Throwable t) {
			return by(level, message == null ? null : message.getFormattedMessage());
		}

		@Override
		public Result filter(Logger l, Level level, Marker m, Object message, Throwable t) {
			return by(level, message == null ? null : message.toString());
		}

		@Override
		public Result filter(Logger l, Level level, Marker m, String message, Object... params) {
			return by(level, message);
		}

		@Override
		public Result filter(Logger l, Level level, Marker m, String message, Object p0) {
			return by(level, message);
		}

		@Override
		public Result filter(Logger l, Level level, Marker m, String message, Object p0, Object p1) {
			return by(level, message);
		}
	}

	private static System.Logger.Level system(Level level) {
		int n = level.intLevel();
		return n <= Level.ERROR.intLevel() ? System.Logger.Level.ERROR
				: n <= Level.WARN.intLevel() ? System.Logger.Level.WARNING
						: n <= Level.INFO.intLevel() ? System.Logger.Level.INFO
								: n <= Level.DEBUG.intLevel() ? System.Logger.Level.DEBUG : System.Logger.Level.TRACE;
	}

	@Override
	public List<String> files() {
		Set<String> found = new LinkedHashSet<>();
		for (Appender a : context.getConfiguration().getAppenders().values()) {
			if (a instanceof FileAppender) {
				found.add(((FileAppender) a).getFileName());
			} else if (a instanceof RollingFileAppender) {
				found.add(((RollingFileAppender) a).getFileName());
			}
		}
		return new ArrayList<>(found);
	}

	@Override
	public void detach() {
		if (context != null) {
			context.removePropertyChangeListener(listener);
			Configuration c = context.getConfiguration();
			c.getRootLogger().removeAppender(NAME);
			c.removeFilter(filter);
			appender.stop();
			filter.stop();
			configured = null;
			context.updateLoggers();
		}
	}
}
