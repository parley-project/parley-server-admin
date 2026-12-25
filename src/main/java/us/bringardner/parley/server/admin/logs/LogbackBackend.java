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

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.slf4j.LoggerFactory;
import org.slf4j.Marker;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggerContextListener;
import ch.qos.logback.classic.spi.ThrowableProxy;
import ch.qos.logback.classic.turbo.TurboFilter;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.AppenderBase;
import ch.qos.logback.core.FileAppender;
import ch.qos.logback.core.spi.FilterReply;

/**
 * {@link LogBackend} for Logback: an appender on the root logger and a turbo filter. Both are put back when Logback reads
 * its configuration again. A logger that is set not to add to the root's appenders is not seen.
 */
public class LogbackBackend implements LogBackend {

	private LoggerContext context;
	private Appender<ILoggingEvent> appender;
	private TurboFilter filter;
	private LoggerContextListener listener;

	@Override
	public String toolName() {
		return "Logback";
	}

	@Override
	public void attach(Sink sink, ServerLevels levels) {
		context = (LoggerContext) LoggerFactory.getILoggerFactory();
		appender = new AppenderBase<ILoggingEvent>() {
			@Override
			protected void append(ILoggingEvent e) {
				Throwable error = e.getThrowableProxy() instanceof ThrowableProxy ? ((ThrowableProxy) e.getThrowableProxy()).getThrowable() : null;
				sink.line(e.getTimeStamp(), system(e.getLevel()), e.getLoggerName(), e.getThreadName(), e.getFormattedMessage(), error);
			}
		};
		appender.setName("parley-server-admin");
		filter = new TurboFilter() {
			@Override
			public FilterReply decide(Marker marker, Logger logger, Level level, String format, Object[] params, Throwable t) {
				if (level == null) {
					return FilterReply.NEUTRAL;
				}
				// asked without a message ("is this level on?"): yes when some server might want it
				if (format == null) {
					return levels.mightWrite(system(level)) ? FilterReply.ACCEPT : FilterReply.NEUTRAL;
				}
				Boolean write = levels.decide(system(level), Thread.currentThread().getName(), format);
				return write == null ? FilterReply.NEUTRAL : write ? FilterReply.ACCEPT : FilterReply.DENY;
			}
		};
		listener = new LoggerContextListener() {
			@Override
			public boolean isResetResistant() {
				return true;
			}

			@Override
			public void onReset(LoggerContext c) {
				add();
			}

			@Override
			public void onStart(LoggerContext c) {
			}

			@Override
			public void onStop(LoggerContext c) {
			}

			@Override
			public void onLevelChange(Logger logger, Level level) {
			}
		};
		add();
		context.addListener(listener);
	}

	private void add() {
		appender.setContext(context);
		appender.start();
		filter.setContext(context);
		filter.start();
		context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).addAppender(appender);
		context.addTurboFilter(filter);
	}

	private static System.Logger.Level system(Level level) {
		int n = level.toInt();
		return n >= Level.ERROR_INT ? System.Logger.Level.ERROR
				: n >= Level.WARN_INT ? System.Logger.Level.WARNING
						: n >= Level.INFO_INT ? System.Logger.Level.INFO
								: n >= Level.DEBUG_INT ? System.Logger.Level.DEBUG : System.Logger.Level.TRACE;
	}

	@Override
	public List<String> files() {
		Set<String> found = new LinkedHashSet<>();
		for (Logger l : context.getLoggerList()) {
			l.iteratorForAppenders().forEachRemaining(a -> {
				if (a instanceof FileAppender) {
					found.add(((FileAppender<?>) a).getFile());
				}
			});
		}
		return new ArrayList<>(found);
	}

	@Override
	public void detach() {
		if (context != null) {
			context.removeListener(listener);
			context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).detachAppender(appender);
			context.getTurboFilterList().remove(filter);
			appender.stop();
			filter.stop();
		}
	}
}
