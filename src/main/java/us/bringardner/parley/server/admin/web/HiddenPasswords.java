package us.bringardner.parley.server.admin.web;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.ObjectMapper;

import us.bringardner.parley.server.admin.DeploySettings;

/**
 * Keeps the passwords the deployment wrote into its data store and user registry addresses ({@code password=...}) from
 * the browser. Such an address reaches the page in more than one way (a message, a difference between two settings, a
 * file setting inside the data store), so the text that goes out is changed as a whole: {@link #hide} puts a mark where
 * a password is, and {@link #restore} puts the password back into what the page sends, so that saving a value the page
 * was given keeps it. A reference such as {@code @file:...} is not a password and is left as it is.
 */
class HiddenPasswords {

	private static final Pattern PASSWORD = Pattern.compile("(?i)password=([^&]+)");
	private static final ObjectMapper JSON = new ObjectMapper();

	/** each password as it is written inside a JSON string */
	private final List<String> secrets = new ArrayList<>();

	HiddenPasswords(Iterable<String> addresses) {
		for (String address : addresses) {
			Matcher m = PASSWORD.matcher(address == null ? "" : address);
			while (m.find()) {
				String secret = m.group(1).trim();
				if (!secret.isEmpty() && !secret.startsWith("@") && !secrets.contains(inJson(secret))) {
					secrets.add(inJson(secret));
				}
			}
		}
	}

	static HiddenPasswords of(DeploySettings settings) {
		List<String> addresses = new ArrayList<>();
		if (settings != null) {
			addresses.add(settings.getDataStore());
			addresses.addAll(settings.getRegistry().values());
		}
		return new HiddenPasswords(addresses);
	}

	/** @return JSON text with a mark where each password was */
	String hide(String json) {
		String ret = json;
		for (int i = 0; i < secrets.size(); i++) {
			ret = Pattern.compile("(?i)(password=)" + Pattern.quote(secrets.get(i))).matcher(ret)
					.replaceAll("$1" + Matcher.quoteReplacement(mark(i)));
		}
		return ret;
	}

	/** @return JSON text from the page with each mark replaced by its password */
	String restore(String json) {
		String ret = json;
		for (int i = 0; i < secrets.size(); i++) {
			ret = Pattern.compile("(?i)(password=)" + Pattern.quote(mark(i))).matcher(ret)
					.replaceAll("$1" + Matcher.quoteReplacement(secrets.get(i)));
		}
		return ret;
	}

	private static String mark(int i) {
		return i == 0 ? "(hidden)" : "(hidden-" + (i + 1) + ")";
	}

	private static String inJson(String s) {
		try {
			String quoted = JSON.writeValueAsString(s);
			return quoted.substring(1, quoted.length() - 1);
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}
}
