/*
 * Copyright 2025 Rockchip Electronics S.LSI Co. LTD
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.settings.rockchip.ethernet;

import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;

import android.app.settings.SettingsEnums;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.InetAddresses;
import android.net.LinkProperties;
import android.net.NetworkInfo;
import android.net.RouteInfo;
import android.os.Bundle;
import android.os.Handler;
import android.os.Message;
import android.os.SystemProperties;
import android.text.TextUtils;
import android.util.Log;

import androidx.preference.SwitchPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceScreen;
import androidx.preference.ListPreference;

import java.util.Collection;
import java.util.HashMap;
import java.util.regex.Pattern;
import java.lang.Integer;
import java.net.InetAddress;
import java.net.Inet4Address;
import java.util.Iterator;
import java.util.ArrayList;
import java.util.List;

/*for 5.0*/
import android.net.EthernetManager;
import android.net.IpConfiguration;
import android.net.IpConfiguration.IpAssignment;
import android.net.IpConfiguration.ProxySettings;
import android.net.StaticIpConfiguration;
import android.net.LinkAddress;
import android.widget.Toast;

import com.android.internal.logging.nano.MetricsProto.MetricsEvent;
import com.android.settings.network.ethernet.EthernetInterface;
import com.android.settings.network.ethernet.EthernetTracker;
import com.android.settings.network.ethernet.EthernetTrackerImpl;
import com.android.settings.rockchip.utils.ReflectUtils;

public class EthernetSettings extends SettingsPreferenceFragment implements
        Preference.OnPreferenceChangeListener,
        EthernetInterface.EthernetInterfaceStateListener,
        EthernetStaticIpDialog.OnStaticIpDialogClickListener {
    private static final String TAG = "EthernetSettings";

    public enum ETHERNET_STATE {
        ETHER_STATE_DISCONNECTED,
        ETHER_STATE_CONNECTING,
        ETHER_STATE_CONNECTED
    }

    private static final String KEY_ETH_IP_ADDRESS = "ip_addr";
    private static final String KEY_ETH_NET_MASK = "netmask";
    private static final String KEY_ETH_GATEWAY = "gateway";
    private static final String KEY_ETH_DNS1 = "dns1";
    private static final String KEY_ETH_DNS2 = "dns2";
    private static final String KEY_ETH_MODE = "mode_select";

    private final static String nullIpInfo = "0.0.0.0";

    private final static String ASSIGN_ETH = "eth0";//eth0 eth1
    private final static String PREFIX_SPLIT = "_";
    private final static String PREFIX_ETH = "eth";

    private final IntentFilter mIntentFilter;
    private EthernetManager mEthManager;
    private EthernetTracker mEthernetTracker;
    Context mContext;
    private EthernetStaticIpDialog mDialog;
    private long mChangeTime;

    private static final int MSG_GET_ETHERNET_STATE = 0;
    private HashMap<String, EthInfo> mEthInfoList;

    private Handler mHandler = new Handler() {
        @Override
        public void handleMessage(Message msg) {
            if (MSG_GET_ETHERNET_STATE == msg.what) {
                handleEtherStateChange(ETHERNET_STATE.values()[msg.arg1],
                        null == msg.obj ? null : String.valueOf(msg.obj));
            }
        }
    };

    @Override
    public int getMetricsCategory() {
        return SettingsEnums.ETHERNET_SETTINGS;
    }

    @Override
    public int getDialogMetricsCategory(int dialogId) {
        return SettingsEnums.ETHERNET_SETTINGS;
    }

    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            log("Action " + action);
            if (ConnectivityManager.CONNECTIVITY_ACTION.equals(action)) {
                NetworkInfo info = intent.getParcelableExtra(ConnectivityManager.EXTRA_NETWORK_INFO);
                Log.v(TAG, "===" + info.toString());
                if (ConnectivityManager.TYPE_ETHERNET == info.getType()) {
                    mHandler.removeMessages(MSG_GET_ETHERNET_STATE);
                    long currentTime = System.currentTimeMillis();
                    int delayTime = 0;
                    if (mChangeTime == 0 || mEthInfoList.size() < 1) {
                        handleEtherStateChange(ETHERNET_STATE.ETHER_STATE_CONNECTING, null);
                        delayTime = 2000;
                    } else if (currentTime - mChangeTime < 1000) {
                        delayTime = 2000;
                    }
                    String currentIfaceName = null;
                    if (mEthInfoList.size() > 1) {
                        handleEtherStateChange(ETHERNET_STATE.ETHER_STATE_CONNECTED, currentIfaceName, delayTime);
                    } else {
                        if (NetworkInfo.State.CONNECTED == info.getState()) {
                            handleEtherStateChange(ETHERNET_STATE.ETHER_STATE_CONNECTED, currentIfaceName, delayTime);
                        } else if (NetworkInfo.State.DISCONNECTED == info.getState()) {
                            handleEtherStateChange(ETHERNET_STATE.ETHER_STATE_DISCONNECTED, currentIfaceName, delayTime);
                        }
                    }
                }
            }
        }
    };

    public EthernetSettings() {
        mIntentFilter = new IntentFilter();
        mIntentFilter.addAction(ConnectivityManager.CONNECTIVITY_ACTION);
    }

    private void handleEtherStateChange(ETHERNET_STATE etherState, String ifaceName, long delayMillis) {
        mHandler.removeMessages(MSG_GET_ETHERNET_STATE);
        if (delayMillis > 0) {
            Message msg = new Message();
            msg.what = MSG_GET_ETHERNET_STATE;
            msg.arg1 = etherState.ordinal();
            msg.obj = ifaceName;
            mHandler.sendMessageDelayed(msg, delayMillis);
        } else {
            handleEtherStateChange(etherState, ifaceName);
        }
    }

    private void handleEtherStateChange(ETHERNET_STATE EtherState, String ifaceName) {
        log("curEtherState " + EtherState + ", ifaceName=" + ifaceName);
        EthInfo ethInfo = new EthInfo();
        switch (EtherState) {
            case ETHER_STATE_DISCONNECTED: {//拔出就全部置0
                ethInfo.setIpAddress(nullIpInfo);
                ethInfo.setNetmask(nullIpInfo);
                ethInfo.setGateway(nullIpInfo);
                ethInfo.setDns1(nullIpInfo);
                ethInfo.setDns2(nullIpInfo);
                if (null == ifaceName) {
                    Iterator<String> iterator = mEthInfoList.keySet().iterator();
                    while (iterator.hasNext()) {
                        String ifaceNameKey = iterator.next();
                        mEthInfoList.put(ifaceNameKey, ethInfo);
                    }
                } else {
                    mEthInfoList.put(ifaceName, ethInfo);
                }
                break;
            }
            case ETHER_STATE_CONNECTING: {
                String mStatusString = this.getResources().getString(R.string.ethernet_info_getting);
                ethInfo.setIpAddress(mStatusString);
                ethInfo.setNetmask(mStatusString);
                ethInfo.setGateway(mStatusString);
                ethInfo.setDns1(mStatusString);
                ethInfo.setDns2(mStatusString);
                if (null == ifaceName) {
                    Iterator<String> iterator = mEthInfoList.keySet().iterator();
                    while (iterator.hasNext()) {
                        String ifaceNameKey = iterator.next();
                        mEthInfoList.put(ifaceNameKey, ethInfo);
                    }
                } else {
                    mEthInfoList.put(ifaceName, ethInfo);
                }
                break;
            }
            case ETHER_STATE_CONNECTED: {
                getEthInfo(null);
                break;
            }
        }

        refreshUI();
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        addPreferencesFromResource(R.xml.ethernet_settings);
        mContext = this.getActivity().getApplicationContext();
        mEthManager = (EthernetManager) getSystemService(Context.ETHERNET_SERVICE);
        mEthernetTracker = EthernetTrackerImpl.getInstance(mContext);
        mEthInfoList = new HashMap<String, EthInfo>();

        if (mEthManager == null) {
            Log.e(TAG, "get ethernet manager failed");
            Toast.makeText(mContext, R.string.disabled_ethernet, Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    private void onInterfaceListChanged(List<EthernetInterface> ethernetInterfaces) {
        log("onInterfaceListChanged");
        initView(ethernetInterfaces);
    }

    private void initView(Collection<EthernetInterface> interfaces) {
        PreferenceScreen preferenceScreen = getPreferenceScreen();
        preferenceScreen.removeAll();
        clearEthInfoList();
        if (interfaces.size() > 0) {
            for (EthernetInterface ethernetInterface : interfaces) {
                String ifaceName = ethernetInterface.getId();
                if (!TextUtils.isEmpty(ASSIGN_ETH) && !ASSIGN_ETH.equals(ifaceName)) {
                    continue;
                }
                // Create Network interface Preference
                String prefix = ifaceName + PREFIX_SPLIT;
                PreferenceCategory ethernetNetInterface = new PreferenceCategory(mContext);
                ethernetNetInterface.setKey(ifaceName);
                ethernetNetInterface.setTitle(ifaceName);

                // Create Ethernet IP Address Preference
                Preference ethernetIpAddrPref = new Preference(mContext);
                ethernetIpAddrPref.setKey(prefix + KEY_ETH_IP_ADDRESS);
                ethernetIpAddrPref.setSummary(R.string.device_info_default);
                ethernetIpAddrPref.setTitle(R.string.ethernet_ip_addr);

                // Create Ethernet Netmask Preference
                Preference ethernetNetmaskPref = new Preference(mContext);
                ethernetNetmaskPref.setKey(prefix + KEY_ETH_NET_MASK);
                ethernetNetmaskPref.setSummary(R.string.device_info_default);
                ethernetNetmaskPref.setTitle(R.string.ethernet_netmask);

                // Create Ethernet Gateway Preference
                Preference ethernetGatewayPref = new Preference(mContext);
                ethernetGatewayPref.setKey(prefix + KEY_ETH_GATEWAY);
                ethernetGatewayPref.setSummary(R.string.device_info_default);
                ethernetGatewayPref.setTitle(R.string.ethernet_gateway);

                // Create Ethernet DNS1 Preference
                Preference ethernetDns1Pref = new Preference(mContext);
                ethernetDns1Pref.setKey(prefix + KEY_ETH_DNS1);
                ethernetDns1Pref.setSummary(R.string.device_info_default);
                ethernetDns1Pref.setTitle(R.string.ethernet_dns1);

                // Create Ethernet DNS2 Preference
                Preference ethernetDns2Pref = new Preference(mContext);
                ethernetDns2Pref.setKey(prefix + KEY_ETH_DNS2);
                ethernetDns2Pref.setSummary(R.string.device_info_default);
                ethernetDns2Pref.setTitle(R.string.ethernet_dns2);

                ListPreference ethernetModePref = new ListPreference(mContext);
                ethernetModePref.setKey(prefix + KEY_ETH_MODE);
                ethernetModePref.setEntries(R.array.ethernet_mode_location);
                ethernetModePref.setEntryValues(R.array.ethernet_mode_values);
                ethernetModePref.setPersistent(true);
                ethernetModePref.setTitle(R.string.ethernet_mode_title);
                ethernetModePref.setOnPreferenceChangeListener(this);

                preferenceScreen.addPreference(ethernetNetInterface);
                ethernetNetInterface.addPreference(ethernetIpAddrPref);
                ethernetNetInterface.addPreference(ethernetNetmaskPref);
                ethernetNetInterface.addPreference(ethernetGatewayPref);
                ethernetNetInterface.addPreference(ethernetDns1Pref);
                ethernetNetInterface.addPreference(ethernetDns2Pref);
                ethernetNetInterface.addPreference(ethernetModePref);

                mEthernetTracker.getInterface(ifaceName).registerListener(this);
                mEthInfoList.put(ifaceName, new EthInfo());
            }
        }
    }

    private Inet4Address getIPv4Address(String text) {
        try {
            return (Inet4Address) InetAddresses.parseNumericAddress(text);
        } catch (IllegalArgumentException | ClassCastException e) {
            return null;
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        log("onResume()");
        mContext.registerReceiver(mReceiver, mIntentFilter);
    }

    @Override
    public void onPause() {
        super.onPause();
        log("onPause()");
        mContext.unregisterReceiver(mReceiver);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        log("onDestroy()");
        mHandler.removeMessages(MSG_GET_ETHERNET_STATE);
        clearEthInfoList();
    }

    @Override
    public void onStart() {
        super.onStart();
        log("onStart()");
        mEthernetTracker.registerInterfaceListener(this::onInterfaceListChanged);
    }

    @Override
    public void onStop() {
        super.onStop();
        log("onStop()");
        mEthernetTracker.unregisterInterfaceListener(this::onInterfaceListChanged);
    }

    @Override
    public void interfaceUpdated() {
        //TODO if the connecting can be obtained, replace the broadcast with this
    }

    private void clearEthInfoList() {
        Iterator<String> iterator = mEthInfoList.keySet().iterator();
        while (iterator.hasNext()) {
            String key = iterator.next();
            mEthernetTracker.getInterface(key).unregisterListener(this);
        }
        mEthInfoList.clear();
    }

    private void setStringSummary(String preference, String value) {
        try {
            findPreference(preference).setSummary(value);
        } catch (RuntimeException e) {
            findPreference(preference).setSummary("");
            log("can't find " + preference);
        }
    }

    private void refreshUI() {
        Iterator<String> iterator = mEthInfoList.keySet().iterator();
        while (iterator.hasNext()) {
            String key = iterator.next();
            String prefix = key + PREFIX_SPLIT;
            EthInfo info = mEthInfoList.get(key);
            log(key + " info = " + info);
            if (info != null) {
                setStringSummary(prefix + KEY_ETH_IP_ADDRESS, info.getIpAddress());
                setStringSummary(prefix + KEY_ETH_NET_MASK, info.getNetmask());
                setStringSummary(prefix + KEY_ETH_GATEWAY, info.getGateway());
                setStringSummary(prefix + KEY_ETH_DNS1, info.getDns1());
                setStringSummary(prefix + KEY_ETH_DNS2, info.getDns2());
                updateCheckbox(key, (ListPreference) findPreference(prefix + KEY_ETH_MODE));
            } else {
                setStringSummary(prefix + KEY_ETH_IP_ADDRESS, nullIpInfo);
                setStringSummary(prefix + KEY_ETH_NET_MASK, nullIpInfo);
                setStringSummary(prefix + KEY_ETH_GATEWAY, nullIpInfo);
                setStringSummary(prefix + KEY_ETH_DNS1, nullIpInfo);
                setStringSummary(prefix + KEY_ETH_DNS2, nullIpInfo);
            }
        }
    }

    private void updateCheckbox(String ifaceName, ListPreference preference) {
        if (mEthManager == null) {
            preference.setSummary("null");
        } else {
            EthernetInterface ethernetInterface = mEthernetTracker.getInterface(ifaceName);
            IpConfiguration ipConfiguration = ethernetInterface.getConfiguration();
            IpAssignment ipAssignment = ipConfiguration.getIpAssignment();
            log("updateCheckbox ipConfiguration = " + ipConfiguration + ", ipAssignment=" + ipAssignment);

            if (ipAssignment == IpAssignment.DHCP || ipAssignment == IpAssignment.UNASSIGNED) {
                preference.setValue("DHCP");
                preference.setSummary(R.string.usedhcp);
            } else {
                preference.setValue("StaticIP");
                preference.setSummary(R.string.usestatic);
            }
        }
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        String key = preference.getKey();
        log("onPreferenceChange key=" + key + ", value=" + newValue);
        String ifaceName = key.split(PREFIX_SPLIT)[0];
        String value = (String) newValue;
        if (value.equals("DHCP")) {
            mChangeTime = System.currentTimeMillis();
            handleEtherStateChange(ETHERNET_STATE.ETHER_STATE_CONNECTING, ifaceName);
            IpConfiguration ipConfiguration = new IpConfiguration();
            ipConfiguration.setIpAssignment(IpAssignment.DHCP);
            ipConfiguration.setProxySettings(ProxySettings.NONE);
            Reflect_setConfiguration(ifaceName, ipConfiguration);
            log(ifaceName + " switch to dhcp");
        } else if (value.equals("StaticIP")) {
            log(ifaceName + " static editor");
            showDialog(Integer.parseInt(ifaceName.replace(PREFIX_ETH, "")));
        }
        return true;
    }

    //将子网掩码转换成ip子网掩码形式，比如输入32输出为255.255.255.255
    public String interMask2String(int prefixLength) {
        String netMask = null;
        int inetMask = prefixLength;

        int part = inetMask / 8;
        int remainder = inetMask % 8;
        int sum = 0;

        for (int i = 8; i > 8 - remainder; i--) {
            sum = sum + (int) Math.pow(2, i - 1);
        }

        if (part == 0) {
            netMask = sum + ".0.0.0";
        } else if (part == 1) {
            netMask = "255." + sum + ".0.0";
        } else if (part == 2) {
            netMask = "255.255." + sum + ".0";
        } else if (part == 3) {
            netMask = "255.255.255." + sum;
        } else if (part == 4) {
            netMask = "255.255.255.255";
        }

        return netMask;
    }

    /*
     * convert subMask string to prefix length
     */
    private int maskStr2InetMask(String maskStr) {
        StringBuffer sb;
        String str;
        int inetmask = 0;
        int count = 0;
        /*
         * check the subMask format
         */
        Pattern pattern = Pattern.compile("(^((\\d|[01]?\\d\\d|2[0-4]\\d|25[0-5])\\.){3}(\\d|[01]?\\d\\d|2[0-4]\\d|25[0-5])$)|^(\\d|[1-2]\\d|3[0-2])$");
        if (pattern.matcher(maskStr).matches() == false) {
            Log.e(TAG, "subMask is error");
            return 0;
        }

        String[] ipSegment = maskStr.split("\\.");
        for (int n = 0; n < ipSegment.length; n++) {
            sb = new StringBuffer(Integer.toBinaryString(Integer.parseInt(ipSegment[n])));
            str = sb.reverse().toString();
            count = 0;
            for (int i = 0; i < str.length(); i++) {
                i = str.indexOf("1", i);
                if (i == -1)
                    break;
                count++;
            }
            inetmask += count;
        }
        return inetmask;
    }

    private IpConfiguration setStaticIpConfiguration(EthInfo info) {

        Inet4Address inetAddr = getIPv4Address(info.getIpAddress());
        int prefixLength = maskStr2InetMask(info.getNetmask());
        InetAddress gatewayAddr = getIPv4Address(info.getGateway());
        InetAddress dnsAddr = getIPv4Address(info.getDns1());

        if (null == inetAddr || inetAddr.getAddress().toString().isEmpty()
                || prefixLength == 0
                || gatewayAddr.toString().isEmpty()
                || dnsAddr.toString().isEmpty()) {
            log("ip,mask or dnsAddr is wrong");
            return null;
        }

        String dnsStr2 = info.getDns2();
        ArrayList<InetAddress> dnsAddrs = new ArrayList<InetAddress>();
        dnsAddrs.add(dnsAddr);
        if (!dnsStr2.isEmpty()) {
            dnsAddrs.add(getIPv4Address(dnsStr2));
        }

        StaticIpConfiguration staticIpConfiguration = new StaticIpConfiguration.Builder()
                .setIpAddress(new LinkAddress(inetAddr, prefixLength))
                .setGateway(gatewayAddr)
                .setDnsServers(dnsAddrs)
                .build();
        log("staticIpConfiguration = " + staticIpConfiguration);
        IpConfiguration ipConfiguration = new IpConfiguration();
        ipConfiguration.setIpAssignment(IpAssignment.STATIC);
        ipConfiguration.setProxySettings(ProxySettings.NONE);
        ipConfiguration.setStaticIpConfiguration(staticIpConfiguration);
        return ipConfiguration;
    }

    private String prefix2netmask(int prefix) {
        int mask = 0xFFFFFFFF << (32 - prefix);
        //Log.d(TAG, "mask = " + mask + " prefix = " + prefix);
        return ((mask >>> 24) & 0xff) + "." + ((mask >>> 16) & 0xff)
                + "." + ((mask >>> 8) & 0xff) + "." + ((mask) & 0xff);
    }

    private EthInfo getEthInfoFromDhcp(String ifaceName) {
        EthInfo ethInfo = new EthInfo();
        EthernetInterface ethernetInterface = mEthernetTracker.getInterface(ifaceName);
        int state = ethernetInterface.getInterfaceState();
        log("getEthInfoFromDhcp " + ifaceName + ", state=" + state);
        if (state != EthernetManager.STATE_LINK_UP) {
            ethInfo.setIpAddress(nullIpInfo);
            ethInfo.setNetmask(nullIpInfo);
            ethInfo.setGateway(nullIpInfo);
            ethInfo.setDns1(nullIpInfo);
            ethInfo.setDns2(nullIpInfo);
            return ethInfo;
        }
        LinkProperties linkProperties = ethernetInterface.getLinkProperties();

        //get ip and netmask
        String ipAddress = nullIpInfo;
        String netmask = nullIpInfo;
        List<LinkAddress> linkAddresses = linkProperties.getLinkAddresses();
        if (!linkAddresses.isEmpty()) {
            for (LinkAddress temp : linkAddresses) {
                if (temp.getAddress() instanceof Inet4Address) {
                    ipAddress = temp.getAddress().getHostAddress();
                    netmask = prefix2netmask(temp.getPrefixLength());
                    break;
                }
            }
        }
        ethInfo.setIpAddress(ipAddress);
        ethInfo.setNetmask(netmask);
        log("IpAddress = " + ipAddress + ", Netmask = " + netmask);

        //get gateway
        String gateway = nullIpInfo;
        for (RouteInfo route : linkProperties.getRoutes()) {
            if (route.hasGateway()) {
                InetAddress temp = route.getGateway();
                log("gateway=" + temp.getHostAddress());
                if (temp instanceof Inet4Address) {
                    gateway = temp.getHostAddress();
                    break;
                }
            }
        }
        ethInfo.setGateway(gateway);
        log("Gateway = " + gateway);

        //get dns
        String dns = "";
        for (InetAddress temp : linkProperties.getDnsServers()) {
            if (temp instanceof Inet4Address) {
                dns += temp.getHostAddress() + ",";
            }
        }
        log("Dns = " + dns);
        if (TextUtils.isEmpty(dns)) {
            ethInfo.setDns1(nullIpInfo);
            ethInfo.setDns2(nullIpInfo);
        } else {
            String[] data = dns.split(",");
            ethInfo.setDns1(data[0]);
            if (data.length > 1) {
                ethInfo.setDns2(data[1]);
            } else {
                ethInfo.setDns2(nullIpInfo);
            }
        }
        return ethInfo;
    }

    public EthInfo getEthInfoFromStaticIp(String ifaceName) {
        EthInfo ethInfo = new EthInfo();
        EthernetInterface ethernetInterface = mEthernetTracker.getInterface(ifaceName);
        int state = ethernetInterface.getInterfaceState();
        log("getEthInfoFromStaticIp " + ifaceName + ", state=" + state);
        IpConfiguration ipConfiguration = ethernetInterface.getConfiguration();
        StaticIpConfiguration staticIpConfiguration = ipConfiguration.getStaticIpConfiguration();
        if (state != EthernetManager.STATE_LINK_UP || null == staticIpConfiguration) {
            ethInfo.setIpAddress(nullIpInfo);
            ethInfo.setNetmask(nullIpInfo);
            ethInfo.setGateway(nullIpInfo);
            ethInfo.setDns1(nullIpInfo);
            ethInfo.setDns2(nullIpInfo);
            return ethInfo;
        }

        LinkAddress ipAddress = staticIpConfiguration.getIpAddress();
        if (ipAddress != null) {
            ethInfo.setIpAddress(ipAddress.getAddress().getHostAddress());
            ethInfo.setNetmask(interMask2String(ipAddress.getPrefixLength()));
            log("IpAddress = " + ethInfo.getIpAddress() + ", Netmask = " + ethInfo.getNetmask());
        }

        InetAddress gateway = staticIpConfiguration.getGateway();
        if (gateway != null) {
            ethInfo.setGateway(gateway.getHostAddress());
            log("Gateway =" + ethInfo.getGateway());
        }

        List<InetAddress> dnsServers = staticIpConfiguration.getDnsServers();
        ethInfo.setDns1(dnsServers.get(0).getHostAddress());
        if (dnsServers.size() > 1) { /* 只保留两个*/
            ethInfo.setDns2(dnsServers.get(1).getHostAddress());
        }
        log("Dns = " + ethInfo.getDns1() + ", " + ethInfo.getDns2());
        return ethInfo;
    }

    private void getEthInfo(String iface) {
        Iterator<String> iterator = mEthInfoList.keySet().iterator();
        while (iterator.hasNext()) {
            String ifaceName = iterator.next();
            if (!TextUtils.isEmpty(iface) && !iface.equals(ifaceName)) {
                continue;
            }
            EthInfo ethInfo = new EthInfo();
            EthernetInterface ethernetInterface = mEthernetTracker.getInterface(ifaceName);
            IpConfiguration ipConfiguration = ethernetInterface.getConfiguration();
            IpAssignment ipAssignment = ipConfiguration.getIpAssignment();
            log("ifaceName = " + ifaceName + " , ipAssignment = " + ipAssignment);
            if (ipAssignment == IpAssignment.DHCP || ipAssignment == IpAssignment.UNASSIGNED) {
                ethInfo = getEthInfoFromDhcp(ifaceName);
            } else if (ipAssignment == IpAssignment.STATIC) {
                ethInfo = getEthInfoFromStaticIp(ifaceName);
            }
            log("ifaceName = " + ifaceName + " , ethInfo = " + ethInfo);
            mEthInfoList.put(ifaceName, ethInfo);
        }
    }

    private void log(String s) {
        Log.d(TAG, s);
    }

    @Override
    public void onStaticIpDialogClick(String ifaceName, EthInfo ethInfo) {
        mEthInfoList.put(ifaceName, ethInfo);
        IpConfiguration ipConfiguration = new IpConfiguration();
        ipConfiguration = setStaticIpConfiguration(ethInfo);
        if (ipConfiguration != null) {
            mChangeTime = System.currentTimeMillis();
            handleEtherStateChange(ETHERNET_STATE.ETHER_STATE_CONNECTING, ifaceName);
            log("set static ip = " + ifaceName + " : " + ipConfiguration);
            Reflect_setConfiguration(ifaceName, ipConfiguration);
        } else {
            Log.e(TAG, "set static ip but ipConfiguration == null");
        }
        updateCheckbox(ifaceName, (ListPreference) findPreference(
                ifaceName + PREFIX_SPLIT + KEY_ETH_MODE));
    }

    @Override
    public Dialog onCreateDialog(int dialogId) {
        log("onCreateDialog " + dialogId);
        String ifaceName = PREFIX_ETH + dialogId;
        mDialog = new EthernetStaticIpDialog(getActivity(), this,
                ifaceName, mEthInfoList.get(ifaceName));
        return mDialog;
    }

    private void Reflect_setConfiguration(String ifaceName, IpConfiguration ipConfiguration) {
        String methodName = "setConfiguration";
        Class<?>[] paramTypes = new Class<?>[]{String.class, IpConfiguration.class};
        Object[] values = new Object[]{ifaceName, ipConfiguration};
        try {
            // 使用反射调用invokeMethod函数来调用setConfiguration方法
            ReflectUtils.invokeMethod(mEthManager, methodName, paramTypes, values);
            // 反射调用成功，现在setConfiguration方法已被调用
        } catch (Exception e) {
            // 反射调用失败，处理错误情况
            e.printStackTrace();
            Log.e(TAG, "setConfiguration error!");
        }
    }

    public static boolean isAvailable() {
        return "true".equals(SystemProperties.get("ro.rk.ethernet_settings"));
    }
}