package us.bringardner.parley.server.admin.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

public class HiddenPasswordsTest {

	private static final ObjectMapper JSON = new ObjectMapper();
	private static final String STORE = "filesource:/a?sourcetype=jdbc&url=jdbc:mysql://h/db&user=u&password=p\"w\\;d$1&group=staff";

	@Test
	public void passwordIsHiddenWhereverTheAddressIsAndPutBack() throws Exception {
		HiddenPasswords passwords = new HiddenPasswords(List.of(STORE, "jdbc:mysql://h/db?password=other"));
		String sent = JSON.writeValueAsString(List.of("can't open " + STORE + ": no", "jdbc:x?password=other"));

		String hidden = passwords.hide(sent);
		assertFalse(hidden.contains("w\\"), hidden);
		assertFalse(hidden.contains("other"), hidden);
		assertEquals("filesource:/a?sourcetype=jdbc&url=jdbc:mysql://h/db&user=u&password=(hidden)&group=staff",
				JSON.readValue(hidden, String[].class)[0].replace("can't open ", "").replace(": no", ""));
		assertEquals(sent, passwords.restore(hidden));
	}

	@Test
	public void aReferenceToAPasswordIsNotAPassword() {
		HiddenPasswords passwords = new HiddenPasswords(List.of("jdbc:x?password=@file:/etc/pw", "/a/folder", ""));
		assertEquals("\"password=@file:/etc/pw\"", passwords.hide("\"password=@file:/etc/pw\""));
	}
}
