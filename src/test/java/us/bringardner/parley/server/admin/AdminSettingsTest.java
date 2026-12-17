package us.bringardner.parley.server.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import us.bringardner.parley.files.FileSource;
import us.bringardner.parley.files.FileSourceFactory;

/** The two files the admin keeps on its own disk: the settings file with the data store, and the secret it may need. */
class AdminSettingsTest {

	@TempDir
	Path tempDir;

	private AdminSettings settings() throws IOException {
		FileSource folder = FileSourceFactory.fileProxyFactory.createFileSource(tempDir.toString());
		AdminSettings s = new AdminSettings(folder.getChild("admin").getChild(AdminSettings.FILE_NAME));
		s.setPermittedRoots(java.util.List.of(tempDir.toString()));
		return s;
	}

	private static boolean ownerOnly(Path file) throws IOException {
		Set<PosixFilePermission> p = Files.getPosixFilePermissions(file);
		return p.stream().allMatch(x -> x.name().startsWith("OWNER"));
	}

	@Test
	void withNoFileNothingIsChosen() throws Exception {
		AdminSettings s = settings();
		assertFalse(s.isConfigured());
		assertNull(s.getDataStore());
		assertTrue(s.getSuggestedDataStore().endsWith("data"), s.getSuggestedDataStore());
		assertThrows(IOException.class, s::open);
	}

	@Test
	void aFolderIsChosenOnceAndKeptInTheSettingsFile() throws Exception {
		AdminSettings s = settings();
		Path store = tempDir.resolve("where-it-goes");
		s.configure(store.toString(), null);
		assertTrue(Files.isDirectory(store), "the folder was made");
		assertTrue(s.isConfigured());
		assertEquals(store.toString(), s.getDataStore());
		assertTrue(s.open().isDirectory());
		Path file = tempDir.resolve("admin").resolve(AdminSettings.FILE_NAME);
		assertTrue(Files.readString(file).contains("dataStore="));
		assertTrue(ownerOnly(file), "only its owner can read the settings file");
		assertFalse(Files.exists(tempDir.resolve("admin").resolve(AdminSettings.SECRET_FILE_NAME)), "no secret, no secret file");

		// another AdminSettings on the same file sees it, as the application does after a restart
		assertEquals(store.toString(), settings().getDataStore());

		IllegalStateException again = assertThrows(IllegalStateException.class, () -> s.configure(tempDir.resolve("other").toString(), null));
		assertTrue(again.getMessage().contains("already"), again.getMessage());
		assertFalse(Files.exists(tempDir.resolve("other")));
	}

	@Test
	void aSecretGoesInAFileOfItsOwnAndTheUrlPointsToIt() throws Exception {
		AdminSettings s = settings();
		Path store = tempDir.resolve("remote-like");
		String url = "filesource:" + store + "?sourcetype=fileproxy";
		s.configure(url, "s3cret-value");
		Path secret = tempDir.resolve("admin").resolve(AdminSettings.SECRET_FILE_NAME);
		assertEquals("s3cret-value", Files.readString(secret, StandardCharsets.UTF_8), "the file holds the secret and nothing else");
		assertTrue(ownerOnly(secret), "only its owner can read the secret file");
		String kept = s.getDataStore();
		assertTrue(kept.startsWith(url + "&password=@file:"), kept);
		assertTrue(kept.endsWith(secret.toString()), kept);
		assertFalse(Files.readString(tempDir.resolve("admin").resolve(AdminSettings.FILE_NAME)).contains("s3cret-value"),
				"the secret is not in the settings file");
		assertFalse(s.getDataStoreForDisplay().contains("password"), "what is shown hides the URL's settings: " + s.getDataStoreForDisplay());
		assertTrue(Files.isDirectory(store));
		assertTrue(s.open().isDirectory());
	}

	@Test
	void whatCantBeUsedIsRefusedAndLeavesNothingBehind() throws Exception {
		AdminSettings s = settings();
		assertThrows(IllegalArgumentException.class, () -> s.configure("  ", null));
		assertThrows(IllegalArgumentException.class, () -> s.configure(tempDir.resolve("x").toString(), "a secret"),
				"a secret goes with a filesource: URL");
		assertThrows(IllegalArgumentException.class,
				() -> s.configure("filesource:" + tempDir.resolve("y") + "?sourcetype=fileproxy&password=abc", "a secret"));
		Path aFile = Files.writeString(tempDir.resolve("a-file"), "not a folder");
		IOException e = assertThrows(IOException.class,
				() -> s.configure("filesource:" + aFile + "?sourcetype=fileproxy", "a secret"));
		assertTrue(e.getMessage().contains("not a folder"), e.getMessage());
		assertFalse(s.isConfigured());
		assertFalse(Files.exists(tempDir.resolve("admin").resolve(AdminSettings.SECRET_FILE_NAME)), "the secret file was taken away again");
		assertFalse(Files.exists(tempDir.resolve("admin").resolve(AdminSettings.FILE_NAME)));
	}

	@Test
	void aPlaceOnThisDiskMustBeInsideAPermittedFolder() throws Exception {
		AdminSettings s = settings();
		assertThrows(IllegalArgumentException.class, () -> s.configure("/etc/not-here", null));
		assertThrows(IllegalArgumentException.class, () -> s.configure(tempDir.resolve("a").resolve("..").resolve("..").resolve("elsewhere").toString(), null),
				"a .. can't take it out");
		assertFalse(s.isConfigured());
		// a link can't take it out either
		Path outside = Files.createTempDirectory("outside");
		try {
			Files.createSymbolicLink(tempDir.resolve("link"), outside);
			assertThrows(IllegalArgumentException.class, () -> s.configure(tempDir.resolve("link").resolve("store").toString(), null));
		} finally {
			Files.deleteIfExists(tempDir.resolve("link"));
			Files.deleteIfExists(outside);
		}
		// the application's own folder is never allowed, nor one that holds it
		s.setForbiddenFolder(tempDir.resolve("war").toString());
		assertThrows(IllegalArgumentException.class, () -> s.configure(tempDir.resolve("war").resolve("data").toString(), null));
		assertThrows(IllegalArgumentException.class, () -> s.configure(tempDir.toString(), null));
		s.configure(tempDir.resolve("fine").toString(), null);
		assertTrue(s.isConfigured());
	}

	@Test
	void anotherDataStoreGetsACopyAndTheOldOneIsLeftAlone() throws Exception {
		AdminSettings s = settings();
		Path one = tempDir.resolve("one");
		s.configure(one.toString(), null);
		Files.createDirectories(one.resolve("sub"));
		Files.writeString(one.resolve("setups.txt"), "x");
		Files.writeString(one.resolve("sub").resolve("deep.txt"), "y");
		Path two = tempDir.resolve("two");
		assertEquals(2, s.change(two.toString(), null));
		assertEquals(two.toString(), s.getDataStore());
		assertEquals("y", Files.readString(two.resolve("sub").resolve("deep.txt")));
		assertTrue(Files.exists(one.resolve("setups.txt")), "the old place is as it was");
		// not into one that has something in it, not into itself, not into or around the old one
		Files.writeString(tempDir.resolve("busy-file"), "z");
		Path busy = tempDir.resolve("busy");
		Files.createDirectories(busy);
		Files.writeString(busy.resolve("a"), "z");
		assertThrows(IllegalArgumentException.class, () -> s.change(busy.toString(), null));
		assertThrows(IllegalArgumentException.class, () -> s.change(two.toString(), null));
		assertThrows(IllegalArgumentException.class, () -> s.change(two.resolve("inner").toString(), null));
		assertEquals(two.toString(), s.getDataStore(), "nothing changed");
	}
}
