package us.bringardner.parley.server.admin;

import java.util.List;

import us.bringardner.parley.core.setting.SettingDescriptor;

/** A server that keeps its data in a data store, as IRC, FTP and the mail servers do: it describes the setting. */
public class DataSampleServer extends SampleServer {

	@Override
	public List<SettingDescriptor> getSettingDescriptors() {
		List<SettingDescriptor> ret = super.getSettingDescriptors();
		ret.add(dataStoreDescriptor());
		return ret;
	}
}
