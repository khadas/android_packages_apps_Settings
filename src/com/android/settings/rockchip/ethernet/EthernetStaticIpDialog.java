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

import java.util.regex.Pattern;

import android.content.Context;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Log;
import android.view.View;
import android.widget.EditText;

class EthernetStaticIpDialog extends AlertDialog implements TextWatcher,
        DialogInterface.OnClickListener {

    private static final String TAG = "EthernetStaticIpDialog";

    public EditText et_ipAddress;
    public EditText et_gateway;
    public EditText et_netmask;
    public EditText et_dns1;
    public EditText et_dns2;

    private final OnStaticIpDialogClickListener mListener;

    private View mView;
    private Context mContext;
    private String mIfaceName;
    private EthInfo mEthInfo;

    public EthernetStaticIpDialog(Context context, OnStaticIpDialogClickListener listener,
                                  String ifaceName, EthInfo ethInfo) {
        super(context);
        mContext = context;
        mListener = listener;
        mIfaceName = ifaceName;
        mEthInfo = ethInfo;
        setCancelable(true);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        mView = getLayoutInflater().inflate(R.layout.static_ip_dialog, null);
        setView(mView);
        setInverseBackgroundForced(true);

        et_ipAddress = (EditText) mView.findViewById(R.id.et_ipAddress);
        et_netmask = (EditText) mView.findViewById(R.id.et_netmask);
        et_gateway = (EditText) mView.findViewById(R.id.et_gateway);
        et_dns1 = (EditText) mView.findViewById(R.id.et_dns1);
        et_dns2 = (EditText) mView.findViewById(R.id.et_dns2);

        et_ipAddress.addTextChangedListener(this);
        et_netmask.addTextChangedListener(this);
        et_gateway.addTextChangedListener(this);
        et_dns1.addTextChangedListener(this);
        et_dns2.addTextChangedListener(this);

        setButton(BUTTON_POSITIVE, mContext.getString(R.string.ethernet_connect), this);
        setButton(BUTTON_NEGATIVE, mContext.getString(R.string.ethernet_cancel), this);
        setTitle(mContext.getString(R.string.ethernet_settings));

        super.onCreate(savedInstanceState);
    }

    @Override
    public void onStart() {
        super.onStart();
        setIpSettingsInfo();
        checkIPValue();
    }

    private void setIpSettingsInfo() {
        et_ipAddress.setText(mEthInfo.getIpAddress());
        et_gateway.setText(mEthInfo.getGateway());
        et_netmask.setText(mEthInfo.getNetmask());
        et_dns1.setText(mEthInfo.getDns1());
        et_dns2.setText(mEthInfo.getDns2());
    }

    private EthInfo saveIpSettingInfo() {
        EthInfo ethInfo = new EthInfo();
        String ipAddr = et_ipAddress.getText().toString();
        String gateway = et_gateway.getText().toString();
        String netMask = et_netmask.getText().toString();
        String dns1 = et_dns1.getText().toString();
        String dns2 = et_dns2.getText().toString();

        ethInfo.setIpAddress(ipAddr);
        ethInfo.setNetmask(netMask);
        ethInfo.setGateway(gateway);
        ethInfo.setDns1(dns1);
        ethInfo.setDns2(dns2);
        return ethInfo;
    }

    /*
     * 返回 指定的 String 是否是 有效的 IP 地址.
     */
    private boolean isValidIpAddress(String value) {
        int start = 0;
        int end = value.indexOf('.');
        int numBlocks = 0;

        while (start < value.length()) {

            if (-1 == end) {
                end = value.length();
            }

            try {
                int block = Integer.parseInt(value.substring(start, end));
                if ((block > 255) || (block < 0)) {
                    Log.w("EthernetIP",
                            "isValidIpAddress() : invalid 'block', block = "
                                    + block);
                    return false;
                }
            } catch (NumberFormatException e) {
                Log.w("EthernetIP", "isValidIpAddress() : e = " + e);
                return false;
            }

            numBlocks++;

            start = end + 1;
            end = value.indexOf('.', start);
        }
        return numBlocks == 4;
    }

    public void checkIPValue() {
        boolean enable = false;
        String ipAddr = et_ipAddress.getText().toString();
        String gateway = et_gateway.getText().toString();
        String netMask = et_netmask.getText().toString();
        String dns1 = et_dns1.getText().toString();
        String dns2 = et_dns2.getText().toString();
        Pattern pattern = Pattern.compile("(^((\\d|[01]?\\d\\d|2[0-4]\\d|25[0-5])\\.){3}(\\d|[01]?\\d\\d|2[0-4]\\d|25[0-5])$)|^(\\d|[1-2]\\d|3[0-2])$"); /*check subnet mask*/
        if (isValidIpAddress(ipAddr) && isValidIpAddress(gateway)
                && isValidIpAddress(dns1) && (pattern.matcher(netMask).matches())) {
            if (TextUtils.isEmpty(dns2)) { // 为空可以不考虑
                enable = true;
            } else {
                if (isValidIpAddress(dns2)) {
                    enable = true;
                } else {
                    enable = false;
                }
            }
        } else {
            enable = false;
        }
        getButton(BUTTON_POSITIVE).setEnabled(enable);
    }

    @Override
    public void afterTextChanged(Editable s) {
        checkIPValue();
    }

    @Override
    public void beforeTextChanged(CharSequence s, int start, int count,
                                  int after) {
        // work done in afterTextChanged
    }

    @Override
    public void onTextChanged(CharSequence s, int start, int before, int count) {
        // work done in afterTextChanged
    }

    @Override
    public void onClick(DialogInterface dialogInterface, int button) {
        if (null == mListener) {
            return;
        }
        if (button == EthernetStaticIpDialog.BUTTON_POSITIVE) {
            mListener.onStaticIpDialogClick(mIfaceName, saveIpSettingInfo());
        }
    }

    public interface OnStaticIpDialogClickListener {
        void onStaticIpDialogClick(String ifaceName, EthInfo info);
    }

}
