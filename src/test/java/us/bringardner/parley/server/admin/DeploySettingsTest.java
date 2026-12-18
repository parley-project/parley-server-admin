package us.bringardner.parley.server.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import us.bringardner.parley.net.server.ServerManagerMain;

/**
 * What a deployer gives: a data store and a user registry, from the settings file of the process that runs the servers (found
 * through the one context parameter PARLEY_CONF), a system property winning over the file.
 */
class DeploySettingsTest {

	@TempDir
	Path folder;

	/** a Parley file, and the settings file of the process beside it, as a deployer has them; what PARLEY_CONF is set to */
	private String deployed(String... lines) throws IOException {
		Files.writeString(folder.resolve(ServerManagerMain.SETTINGS_FILE), String.join("\n", lines) + "\n", StandardCharsets.UTF_8);
		return folder.resolve("parley.properties").toString();
	}

	private String savedStore;
	private String savedRegistry;

	@BeforeEach
	void clear() {
		savedStore = System.getProperty(DeploySettings.DATA_STORE);
		savedRegistry = System.getProperty(DeploySettings.REGISTRY);
		System.clearProperty(DeploySettings.DATA_STORE);
		System.clearProperty(DeploySettings.REGISTRY);
	}

	@AfterEach
	void restore() {
		restore(DeploySettings.DATA_STORE, savedStore);
		restore(DeploySettings.REGISTRY, savedRegistry);
	}

	private static void restore(String name, String value) {
		if (value == null) {
			System.clearProperty(name);
		} else {
			System.setProperty(name, value);
		}
	}

	@Test
	void bothAreNeededAndTheMissingOneIsNamed() throws IOException {
		String none = deployed("parley.manager.jmxPort=9020");
		DeploySettings d = DeploySettings.of(none);
		assertFalse(d.isComplete());
		assertEquals(2, d.missing().size());
		assertTrue(d.missingMessage().contains(DeploySettings.DATA_STORE));
		assertTrue(d.missingMessage().contains(DeploySettings.REGISTRY));
		assertTrue(d.missingMessage().contains(ServerManagerMain.SETTINGS_FILE), "it says which file to set them in: " + d.missingMessage());

		DeploySettings storeOnly = DeploySettings.of(deployed(DeploySettings.DATA_STORE + "=/var/lib/parley"));
		assertEquals(1, storeOnly.missing().size());
		assertTrue(storeOnly.missing().get(0).contains(DeploySettings.REGISTRY));

		DeploySettings both = DeploySettings.of(deployed(DeploySettings.DATA_STORE + "=/var/lib/parley", DeploySettings.REGISTRY + "=x.Registry"));
		assertTrue(both.isComplete());
		assertEquals("", both.missingMessage());
	}

	/** the Parley file may be named by a file source address, as everything else in Parley can be */
	@Test
	void theParleyFileMayBeAFileSourceAddress() throws IOException {
		deployed(DeploySettings.DATA_STORE + "=/by/url", DeploySettings.REGISTRY + "=x.Registry");
		String url = us.bringardner.parley.files.FileSource.of(folder.resolve("parley.properties").toFile()).toURL().toString();
		assertTrue(url.startsWith("filesource:"), url);
		DeploySettings d = DeploySettings.of(url);
		assertEquals("/by/url", d.getDataStore());
		assertTrue(d.isComplete(), d.missingMessage());
		// a file that is not there says where it looked, as the path it is and not as a path made from the address
		Path other = Files.createDirectory(folder.resolve("elsewhere"));
		String missing = DeploySettings.of(us.bringardner.parley.files.FileSource.of(other.resolve("parley.properties").toFile()).toURL().toString()).missingMessage();
		assertTrue(missing.contains(other.resolve(ServerManagerMain.SETTINGS_FILE).toString()), missing);
	}

	@Test
	void aFileThatIsNotThereIsAllMissing() {
		DeploySettings d = DeploySettings.of(folder.resolve("parley.properties").toString());
		assertEquals(2, d.missing().size());
		assertTrue(d.missingMessage().contains(folder.resolve(ServerManagerMain.SETTINGS_FILE).toString()), d.missingMessage());
	}

	@Test
	void aSystemPropertyWinsOverTheFileAsItDoesForTheProcess() throws IOException {
		String conf = deployed(DeploySettings.DATA_STORE + "=/from/file", DeploySettings.REGISTRY + "=from.File", DeploySettings.REGISTRY + ".url=jdbc:file");
		assertEquals("/from/file", DeploySettings.of(conf).getDataStore());
		System.setProperty(DeploySettings.DATA_STORE, "/from/property");
		DeploySettings d = DeploySettings.of(conf);
		assertEquals("/from/property", d.getDataStore());
		assertEquals("from.File", d.getRegistry().get(DeploySettings.REGISTRY), "a value the property lacks comes from the file");
		assertEquals("jdbc:file", d.getRegistry().get(DeploySettings.REGISTRY + ".url"));
	}

	@Test
	void thePortAndTheSystemServiceFlagComeFromTheSameFile() throws IOException {
		DeploySettings d = DeploySettings.of(deployed(DeploySettings.JMX_PORT + "=9055", DeploySettings.SYSTEM_MANAGER + "=true"));
		assertEquals("9055", d.get(DeploySettings.JMX_PORT, "9020"));
		assertEquals("true", d.get(DeploySettings.SYSTEM_MANAGER, "false"));
		assertEquals("9020", DeploySettings.of(deployed("a=b")).get(DeploySettings.JMX_PORT, "9020"), "the default when the file has none");
	}

	@Test
	void onlyTheRegistrysOwnSettingsArePassedToTheProcess() {
		DeploySettings d = new DeploySettings(" /store ", Map.of(DeploySettings.REGISTRY, "x.Registry", DeploySettings.REGISTRY + ".url", "jdbc:x",
				DeploySettings.REGISTRY + ".password", "pw", "parley.other", "no", DeploySettings.REGISTRY + "x", "no"));
		Map<String, String> passed = d.forManager();
		assertEquals("/store", passed.get(DeploySettings.DATA_STORE));
		assertEquals("jdbc:x", passed.get(DeploySettings.REGISTRY + ".url"));
		assertEquals("pw", passed.get(DeploySettings.REGISTRY + ".password"));
		assertFalse(passed.containsKey("parley.other"));
		assertFalse(passed.containsKey(DeploySettings.REGISTRY + "x"));
		assertEquals(4, passed.size());
	}

	@Test
	void differencesAreSaidInWordsAndASecretOnlyHereIsNotOne() {
		DeploySettings d = new DeploySettings("/store", Map.of(DeploySettings.REGISTRY, "x.Registry", DeploySettings.REGISTRY + ".url", "jdbc:x",
				DeploySettings.REGISTRY + ".password", "pw"));
		assertEquals(List.of(), d.differences("/store/", Map.of(DeploySettings.REGISTRY, "x.Registry", DeploySettings.REGISTRY + ".url", "jdbc:x")));
		List<String> differs = d.differences("/other", Map.of(DeploySettings.REGISTRY, "y.Registry", DeploySettings.REGISTRY + ".url", "jdbc:x"));
		assertEquals(2, differs.size(), differs.toString());
		assertTrue(differs.get(0).contains("/store") && differs.get(0).contains("/other"), differs.toString());
		assertTrue(differs.get(1).startsWith(DeploySettings.REGISTRY + " "), differs.toString());
		// the process has no registry at all
		assertEquals(1, d.differences("/store", Map.of()).size());
	}
}
