package us.bringardner.parley.server.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/** Decisions (Dec 18 2026, T248, T250): a file a setting names is a path inside the servers folder of the data store */
class DataStoreFilesTest {

	@Test
	void aPathInsideTheFolderIsAcceptedAndABlankValueIsLeftAlone() {
		assertNull(DataStoreFiles.problem("tls/server.p12"));
		assertNull(DataStoreFiles.problem("server.p12"));
		assertNull(DataStoreFiles.problem("a/b..c/d.p12"));
		assertNull(DataStoreFiles.problem(""));
		assertNull(DataStoreFiles.problem(null));
	}

	@Test
	void aPathThatLeavesTheFolderIsRefused() {
		for (String v : new String[] { "/etc/x.p12", "\\x.p12", "~/x.p12", "C:\\keys\\x.p12", "c:/x.p12", "../x.p12", "tls/../../x.p12",
				"tls\\..\\x.p12", "filesource:/x?sourcetype=memory", "FileSource:/x?sourcetype=memory" }) {
			assertNotNull(DataStoreFiles.problem(v), v);
		}
	}

	@Test
	void aDataStoreThatIsAFolderGivesAPathOnTheMachine() {
		assertEquals("/data/parley/servers/tls/x.p12", new DataStoreFiles("/data/parley").forServer("tls/x.p12"));
		assertEquals("/data/parley/servers/tls/x.p12", new DataStoreFiles("/data/parley/").forServer("./tls/x.p12"));
		assertEquals("/data/parley/servers/x.p12", new DataStoreFiles(" /data/parley ").forServer("x.p12"));
	}

	@Test
	void aDataStoreThatIsAUrlKeepsItsSettingsAfterThePath() {
		assertEquals("filesource:/store/servers/tls/x.p12?sourcetype=jdbc&url=db",
				new DataStoreFiles("filesource:/store?sourcetype=jdbc&url=db").forServer("tls/x.p12"));
		assertEquals("filesource:/servers/x.p12?sourcetype=memory",
				new DataStoreFiles("filesource:/?sourcetype=memory").forServer("x.p12"));
	}
}
