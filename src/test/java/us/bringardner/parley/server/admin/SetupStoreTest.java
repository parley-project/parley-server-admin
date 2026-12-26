package us.bringardner.parley.server.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import us.bringardner.parley.files.FileSource;
import us.bringardner.parley.files.FileSourceFactory;

class SetupStoreTest {

	private FileSource folder;

	@BeforeEach
	void folder() throws IOException {
		folder = FileSourceFactory.fileProxyFactory.getTempDirectory().getChild("setup-store-test-" + System.nanoTime());
	}

	@AfterEach
	void clean() throws IOException {
		delete(folder);
	}

	private static void delete(FileSource f) throws IOException {
		if (f.exists()) {
			if (f.isDirectory()) {
				for (FileSource child : f.listFiles()) {
					delete(child);
				}
			}
			f.delete();
		}
	}

	@Test
	void nothingIsInstalledInAFolderThatDoesNotExist() {
		assertEquals(0, new SetupStore(folder).list().size());
		assertNull(new SetupStore(folder).get("none"));
	}

	@Test
	void whatIsInstalledIsThereForANewStore() {
		Map<String, String> values = new LinkedHashMap<>();
		values.put("parley.x.port", "99");
		values.put("parley.x.text", "a=b, c\nd");
		Setup made = new SetupStore(folder).create("FtpServer", "Line one,\ntwo", values);

		// a new store over the same folder: what is kept is in the files, not in the object
		List<Setup> list = new SetupStore(folder).list();
		assertEquals(1, list.size());
		assertEquals(made.getId(), list.get(0).getId());
		assertEquals("FtpServer", list.get(0).getKind());
		assertEquals("Line one,\ntwo", list.get(0).getName(), "a name with a comma and a line break survives");
		assertEquals(values, list.get(0).getValues());
	}

	@Test
	void whileReadingOnceAFileIsNotReadAgain() {
		SetupStore store = new SetupStore(folder);
		store.setGlobal(Map.of("a", "1"));
		try (SetupStore.ReadOnce once = store.readOnce()) {
			assertEquals("1", store.getGlobal().get("a"));
			new SetupStore(folder).setGlobal(Map.of("a", "2")); // made elsewhere
			assertEquals("1", store.getGlobal().get("a"), "what was read is kept");
			try (SetupStore.ReadOnce inner = store.readOnce()) {
				assertEquals("1", store.getGlobal().get("a"));
			}
			assertEquals("1", store.getGlobal().get("a"), "closing an inner one ends nothing");
		}
		assertEquals("2", store.getGlobal().get("a"), "read again afterwards");
	}

	@Test
	void whileReadingOnceItsOwnChangesAreSeen() {
		SetupStore store = new SetupStore(folder);
		try (SetupStore.ReadOnce once = store.readOnce()) {
			assertEquals(0, store.list().size(), "no files yet");
			Setup made = store.create("FtpServer", "one", Map.of("a", "1"));
			assertEquals(1, store.list().size());
			store.update(made.getId(), "one", Map.of("a", "2"));
			assertEquals("2", store.get(made.getId()).getValues().get("a"));
			store.delete(made.getId());
			assertEquals(0, store.list().size());
		}
	}

	@Test
	void changingKeepsTheIdAndTheKind() {
		SetupStore store = new SetupStore(folder);
		Setup a = store.create("A", "first", Map.of("k", "1"));
		Setup b = store.create("B", "second", Map.of());
		Setup changed = store.update(a.getId(), "renamed", Map.of("k", "2"));
		assertEquals(a.getId(), changed.getId());
		assertEquals("A", changed.getKind());
		Setup read = store.get(a.getId());
		assertEquals("renamed", read.getName());
		assertEquals("2", read.getValues().get("k"));
		assertNotNull(store.get(b.getId()));
		assertEquals(List.of(a.getId(), b.getId()), List.of(store.list().get(0).getId(), store.list().get(1).getId()));
		assertNull(store.update("none", "x", Map.of()));
	}

	@Test
	void aGroupAndItsMembersAreKept() {
		SetupStore store = new SetupStore(folder);
		Group g = store.createGroup("Mail, suite", Map.of("dataStore", "/mail"));
		Setup a = store.create("SmtpServer", "smtp", g.getId(), Map.of("parley.smtp.port", "2525"));
		Setup b = store.create("ImapServer", "imap", Map.of());

		store = new SetupStore(folder);
		assertEquals(1, store.listGroups().size());
		assertEquals("Mail, suite", store.getGroup(g.getId()).getName());
		assertEquals(Map.of("dataStore", "/mail"), store.getGroup(g.getId()).getValues());
		assertEquals(g.getId(), store.get(a.getId()).getGroup());
		assertEquals("", store.get(b.getId()).getGroup(), "not in a group");

		// a member is moved with its settings: the id and the kind stay
		Setup moved = store.update(b.getId(), "imap", g.getId(), Map.of());
		assertEquals(g.getId(), moved.getGroup());
		assertEquals("ImapServer", moved.getKind());
		// the three-argument update keeps the group
		assertEquals(g.getId(), store.update(b.getId(), "imap2", Map.of()).getGroup());
		assertEquals(Map.of("dataStore", "/other"), store.updateGroup(g.getId(), "Mail", Map.of("dataStore", "/other")).getValues());
		assertNull(store.updateGroup("none", "x", Map.of()));
		assertNull(store.getGroup("none"));
	}

	@Test
	void anIndexFromBeforeGroupsIsRead() throws IOException {
		folder.mkdirs();
		try (java.io.OutputStream out = folder.getChild(SetupStore.INDEX).getOutputStream()) {
			out.write("# uuid,kind,name\nabc,FtpServer,old+one\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
		}
		Setup s = new SetupStore(folder).get("abc");
		assertEquals("old one", s.getName());
		assertEquals("", s.getGroup());
	}

	@Test
	void aDeletedServerIsGoneWithItsSettingsFile() throws IOException {
		SetupStore store = new SetupStore(folder);
		Setup keep = store.create("FtpServer", "keep", Map.of("a", "1"));
		Setup gone = store.create("FtpServer", "gone", Map.of("a", "2"));

		assertTrue(store.delete(gone.getId()));
		assertFalse(store.delete(gone.getId()), "a second delete finds nothing");

		List<Setup> list = new SetupStore(folder).list();
		assertEquals(1, list.size());
		assertEquals(keep.getId(), list.get(0).getId());
		assertFalse(folder.getChild("ftpserver-" + gone.getId() + ".properties").exists());
		assertTrue(folder.getChild("ftpserver-" + keep.getId() + ".properties").exists());
	}

	/** Decision (Dec 18 2026, T260): a settings file is named for what it is for, so a person looking at the folder can tell */
	@Test
	void aSettingsFileIsNamedForWhatItIsFor() throws IOException {
		SetupStore store = new SetupStore(folder);
		Setup s = store.create("IrcServer", "irc", Map.of("a", "1"));
		Group g = store.createGroup("suite", Map.of("b", "2"));
		store.setGlobal(Map.of("c", "3"));

		assertTrue(folder.getChild("ircserver-" + s.getId() + ".properties").exists());
		assertTrue(folder.getChild("group-" + g.getId() + ".properties").exists());
		assertTrue(folder.getChild(SetupStore.GLOBAL).exists());
		assertFalse(folder.getChild(s.getId() + ".properties").exists(), "no file is named by the bare id");

		SetupStore again = new SetupStore(folder);
		assertEquals("1", again.get(s.getId()).getValues().get("a"));
		assertEquals("2", again.getGroup(g.getId()).getValues().get("b"));
		assertEquals("3", again.getGlobal().get("c"));

		store.updateGroup(g.getId(), "suite", Map.of("b", "9"));
		assertEquals("9", new SetupStore(folder).getGroup(g.getId()).getValues().get("b"));
		assertTrue(store.deleteGroup(g.getId()));
		assertFalse(folder.getChild("group-" + g.getId() + ".properties").exists());
	}

	@Test
	void aKindWithOddCharactersMakesASafeFileName() {
		assertEquals("ircserver-x.properties", SetupStore.setupFile("IrcServer", "x"));
		assertEquals("us.bringardnerftp.ftpserver-x.properties", SetupStore.setupFile("us.bringardner/ftp.FtpServer", "x"));
		assertEquals("server-x.properties", SetupStore.setupFile("", "x"));
	}

	@Test
	void aGroupWithServersInItIsNotDeleted() throws IOException {
		SetupStore store = new SetupStore(folder);
		Group g = store.createGroup("Mail", Map.of("x", "1"));
		Setup member = store.create("FtpServer", "ftp one", g.getId(), Map.of());

		IllegalStateException e = assertThrows(IllegalStateException.class, () -> store.deleteGroup(g.getId()));
		assertTrue(e.getMessage().contains("ftp one"), e.getMessage());
		assertNotNull(store.getGroup(g.getId()), "nothing was removed");

		// once the server is gone the group goes, with its settings file
		assertTrue(store.delete(member.getId()));
		assertTrue(store.deleteGroup(g.getId()));
		assertFalse(store.deleteGroup(g.getId()));
		assertEquals(0, new SetupStore(folder).listGroups().size());
		assertFalse(folder.getChild(g.getId() + ".properties").exists());
	}
}
