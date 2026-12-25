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

import java.util.List;

import us.bringardner.parley.logging.LogFilter;
import us.bringardner.parley.logging.LogReceiver;
import us.bringardner.parley.logging.ParleyLogger;

/** {@link LogBackend} for Parley's own logger (parley-logging) */
public class ParleyBackend implements LogBackend {

	private LogReceiver receiver;

	@Override
	public String toolName() {
		return "Parley logging";
	}

	@Override
	public void attach(Sink sink, ServerLevels levels) {
		receiver = sink::line;
		ParleyLogger.addReceiver(receiver);
		ParleyLogger.setFilter(new LogFilter() {
			@Override
			public boolean mightWrite(System.Logger.Level level, String logger) {
				return levels.mightWrite(level);
			}

			@Override
			public Boolean decide(System.Logger.Level level, String logger, String thread, String message) {
				return levels.decide(level, thread, message);
			}
		});
	}

	@Override
	public List<String> files() {
		String file = System.getProperty(ParleyLogger.PROPERTY_LOG_FILE, "").trim();
		return file.isEmpty() || file.startsWith("System.") ? List.of() : List.of(file);
	}

	@Override
	public void detach() {
		ParleyLogger.setFilter(null);
		if (receiver != null) {
			ParleyLogger.removeReceiver(receiver);
		}
	}
}
