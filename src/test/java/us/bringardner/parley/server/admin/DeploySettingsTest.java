package us.bringardner.parley.server.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** What a deployer gives: a data store and a user registry, from the context file first, then system properties. */
class DeploySettingsTest {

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
	void bothAreNeededAndTheMissingOneIsNamed() {
		DeploySettings none = DeploySettings.of(Map.of());
		assertFalse(none.isComplete());
		assertEquals(2, none.missing().size());
		assertTrue(none.missingMessage().contains(DeploySettings.DATA_STORE));
		assertTrue(none.missingMessage().contains(DeploySettings.REGISTRY));

		DeploySettings storeOnly = DeploySettings.of(Map.of(DeploySettings.DATA_STORE, "/var/lib/parley"));
		assertEquals(1, storeOnly.missing().size());
		assertTrue(storeOnly.missing().get(0).contains(DeploySettings.REGISTRY));

		DeploySettings both = DeploySettings.of(Map.of(DeploySettings.DATA_STORE, "/var/lib/parley", DeploySettings.REGISTRY, "x.Registry"));
		assertTrue(both.isComplete());
		assertEquals("", both.missingMessage());
	}

	@Test
	void theContextFileWinsOverASystemProperty() {
		System.setProperty(DeploySettings.DATA_STORE, "/from/property");
		System.setProperty(DeploySettings.REGISTRY, "from.Property");
		assertEquals("/from/property", DeploySettings.of(Map.of()).getDataStore());
		DeploySettings both = DeploySettings.of(Map.of(DeploySettings.DATA_STORE, "/from/context"));
		assertEquals("/from/context", both.getDataStore());
		assertEquals("from.Property", both.getRegistry().get(DeploySettings.REGISTRY), "a value the context lacks comes from the property");
	}

	@Test
	void onlyTheRegistrysOwnSettingsArePassedToTheProcess() {
		DeploySettings d = new DeploySettings(" /store ", Map.of(DeploySettings.REGISTRY, "x.Registry", DeploySettings.REGISTRY + ".url", "jdbc:x",
				DeploySettings.REGISTRY + ".password", "pw", "parley.other", "no", DeploySettings.REGISTRY + "x", "no"));
		Map<String, String> passed = d.forManager();
		assertEquals("/store", passed.get(DeploySettings.MANAGER_DATA_STORE));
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
