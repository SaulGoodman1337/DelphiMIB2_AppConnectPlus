package aacar;

import de.vw.mib.bap.mqbab2.common.api.phone.PhoneService;
import java.util.Iterator;

/**
 * Delegating PhoneService for the BAP telephone functions (cluster). Only
 * getPhonePresets() (used by BAP FavoriteList, function 60, and nothing else
 * in H29.319.115) is replaced by the vehicle value list while it is active and
 * no call is running. Everything else goes to the OEM PhoneASLDataAdapter.
 * Generated from the OEM interface (83 methods).
 */
final class PhoneServiceWrapper implements PhoneService {
    final PhoneService d;
    volatile Object[] presets;   /* PresetElement[] or null = OEM favourites */
    volatile int where = FAV;    /* lists that show the values */
    static final int FAV = 1, MIXED = 2, MISSED = 4, DIALED = 8, RECEIVED = 16;
    /* which lists the cluster asks for (diagnostics): fav, mixed, missed, dialed, received */
    final int[] asked = new int[5];
    /* phone home screen texts (display only), null = OEM */
    volatile String netText, devText;

    private Iterator ours(int list) {
        Object[] p = presets;
        if (p == null || (where & list) == 0) return null;
        try {
            if (!d.isPhoneCallActive() && d.getCurrentPhoneCallCount() == 0) return new ArrayIterator(p);
        } catch (Throwable e) {
        }
        return null;
    }

    PhoneServiceWrapper(PhoneService original) {
        d = original;
    }

    public Iterator getPhonePresets() {
        asked[0]++;
        Iterator o = ours(FAV);
        return o != null ? o : d.getPhonePresets();
    }

    public void addPhoneServiceListener(de.vw.mib.bap.mqbab2.common.api.phone.PhoneServiceListener a0, int[] a1) {
        d.addPhoneServiceListener(a0, a1);
    }

    public void removePhoneServiceListener(de.vw.mib.bap.mqbab2.common.api.phone.PhoneServiceListener a0, int[] a1) {
        d.removePhoneServiceListener(a0, a1);
    }

    public void addHMIEventListener(de.vw.mib.bap.mqbab2.common.api.hmi.HMIEventListener a0, int[] a1) {
        d.addHMIEventListener(a0, a1);
    }

    public void removeHMIEventListener(de.vw.mib.bap.mqbab2.common.api.hmi.HMIEventListener a0, int[] a1) {
        d.removeHMIEventListener(a0, a1);
    }

    public java.util.Iterator getCallInformations() {
        return d.getCallInformations();
    }

    public java.util.Iterator getConferenceCallInformations() {
        return d.getConferenceCallInformations();
    }

    /** Phone home screen in the cluster: shows the value text when set (display only). */
    public java.lang.String getBluetoothDeviceName() {
        String t = devText;
        return t != null ? t : d.getBluetoothDeviceName();
    }

    /** Phone home screen in the cluster: shows the value text when set (display only). */
    public java.lang.String getBluetoothExternalDeviceName() {
        String t = devText;
        return t != null ? t : d.getBluetoothExternalDeviceName();
    }

    public boolean isBluetoothConnectedUserPopUpVisible() {
        return d.isBluetoothConnectedUserPopUpVisible();
    }

    public int getTelephoneFeatures() {
        return d.getTelephoneFeatures();
    }

    public int getCurrentPhoneProfile() {
        return d.getCurrentPhoneProfile();
    }

    public int getCurrentPhoneMediaProfile() {
        return d.getCurrentPhoneMediaProfile();
    }

    public int getCurrentPhoneOtherProfile() {
        return d.getCurrentPhoneOtherProfile();
    }

    public java.util.Iterator getMixedCalls() {
        asked[1]++;
        Iterator o = ours(MIXED);
        return o != null ? o : d.getMixedCalls();
    }

    public int getDataVolumeState() {
        return d.getDataVolumeState();
    }

    public int getDataVolumeUplink() {
        return d.getDataVolumeUplink();
    }

    public int getDataVolumeDownlink() {
        return d.getDataVolumeDownlink();
    }

    public java.util.Iterator getDialedCalls() {
        asked[3]++;
        Iterator o = ours(DIALED);
        return o != null ? o : d.getDialedCalls();
    }

    public boolean isPhoneLineFree() {
        return d.isPhoneLineFree();
    }

    public java.lang.String getLastDialedNumber() {
        return d.getLastDialedNumber();
    }

    public int getNetworkState() {
        return d.getNetworkState();
    }

    /** Phone home screen in the cluster: shows the value text when set (display only). */
    public java.lang.String getNetworkName() {
        String t = netText;
        return t != null ? t : d.getNetworkName();
    }

    public int getNetworkType() {
        return d.getNetworkType();
    }

    public int getDialingFailedReason() {
        return d.getDialingFailedReason();
    }

    public int getSelectedNumberType() {
        return d.getSelectedNumberType();
    }

    public java.lang.String getEmergencyCallNumber() {
        return d.getEmergencyCallNumber();
    }

    public java.lang.String getServiceCallNumber() {
        return d.getServiceCallNumber();
    }

    public java.lang.String getInfoCallNumber() {
        return d.getInfoCallNumber();
    }

    public java.lang.String getMailboxCallNumber() {
        return d.getMailboxCallNumber();
    }

    public int getNetworkAccessDeviceState() {
        return d.getNetworkAccessDeviceState();
    }

    public int getPhoneActivationState() {
        return d.getPhoneActivationState();
    }

    public int getBluetoothState() {
        return d.getBluetoothState();
    }

    public int getBluetoothVisibility() {
        return d.getBluetoothVisibility();
    }

    public boolean isPhonePrivacyModeActive() {
        return d.isPhonePrivacyModeActive();
    }

    public int getSimCardReaderType() {
        return d.getSimCardReaderType();
    }

    public int getBluetoothSoftwareDownloadState() {
        return d.getBluetoothSoftwareDownloadState();
    }

    public boolean isRemoteSimAccessProfileSupported() {
        return d.isRemoteSimAccessProfileSupported();
    }

    public int getSimCardState() {
        return d.getSimCardState();
    }

    public boolean isExternalPhoneAvailable() {
        return d.isExternalPhoneAvailable();
    }

    public boolean isInternalPhoneAvailable() {
        return d.isInternalPhoneAvailable();
    }

    public boolean isNetworkingInternalSimDataModeOnly() {
        return d.isNetworkingInternalSimDataModeOnly();
    }

    public int getCurrentPhoneCallCount() {
        return d.getCurrentPhoneCallCount();
    }

    public boolean isHandsfreeAudioEnabled() {
        return d.isHandsfreeAudioEnabled();
    }

    public int getPhoneLockState() {
        return d.getPhoneLockState();
    }

    public boolean isMicrophoneMuted() {
        return d.isMicrophoneMuted();
    }

    public boolean isRingtoneMuted() {
        return d.isRingtoneMuted();
    }

    public int getCurrentMissedCallsCount() {
        return d.getCurrentMissedCallsCount();
    }

    public java.util.Iterator getMissedCalls() {
        asked[2]++;
        Iterator o = ours(MISSED);
        return o != null ? o : d.getMissedCalls();
    }

    public int getPhoneBatteryLevelWarning() {
        return d.getPhoneBatteryLevelWarning();
    }

    public int getPhoneBatteryLevel() {
        return d.getPhoneBatteryLevel();
    }

    public boolean isPhoneCallActive() {
        return d.isPhoneCallActive();
    }

    public boolean isSignalStrengthAvailable() {
        return d.isSignalStrengthAvailable();
    }

    public int getSignalStrength() {
        return d.getSignalStrength();
    }

    public int getContactsDownloadStatus() {
        return d.getContactsDownloadStatus();
    }

    public java.util.Iterator getReceivedCalls() {
        asked[4]++;
        Iterator o = ours(RECEIVED);
        return o != null ? o : d.getReceivedCalls();
    }

    public boolean isMessagingAvailable() {
        return d.isMessagingAvailable();
    }

    public int getNumberOfNewMessages() {
        return d.getNumberOfNewMessages();
    }

    public boolean isMessageStorageFull() {
        return d.isMessageStorageFull();
    }

    public boolean isCallForwardingAvailable() {
        return d.isCallForwardingAvailable();
    }

    public java.util.Iterator getCallForwardings() {
        return d.getCallForwardings();
    }

    public int getPhoneDataConnectionType() {
        return d.getPhoneDataConnectionType();
    }

    public void setMicrophoneMute(boolean a0) {
        d.setMicrophoneMute(a0);
    }

    public void setRingtoneMute(boolean a0) {
        d.setRingtoneMute(a0);
    }

    public void clearNewMessageCounter() {
        d.clearNewMessageCounter();
    }

    public void startEmergencyCall() {
        d.startEmergencyCall();
    }

    public void startEmergencyCallInternal() {
        d.startEmergencyCallInternal();
    }

    public void abortEmergencyCall() {
        d.abortEmergencyCall();
    }

    public void acceptCall(int a0) {
        d.acceptCall(a0);
    }

    public void acceptResponseAndHoldCall(int a0) {
        d.acceptResponseAndHoldCall(a0);
    }

    public void joinCallToConference(int a0) {
        d.joinCallToConference(a0);
    }

    public void splitCallFromConference(int a0) {
        d.splitCallFromConference(a0);
    }

    public void hangUpCall(int a0) {
        d.hangUpCall(a0);
    }

    public void replaceActiveWithIncomingCall() {
        d.replaceActiveWithIncomingCall();
    }

    public void removeCallFromConference(int a0) {
        d.removeCallFromConference(a0);
    }

    /** Our list entries never reach the phone (see PhoneList.isOurs). */
    public void startCall(long a0, java.lang.String a1) {
        if (PhoneList.isOurs(a0, a1)) {
            PhoneList.selected(a1);
            return;
        }
        d.startCall(a0, a1);
    }

    /** DialNumber (cluster "call this favourite") ends here; ours are swallowed. */
    public void setNumberForDailing(java.lang.String a0) {
        if (PhoneList.isOurs(-1, a0)) {
            PhoneList.selected(a0);
            return;
        }
        d.setNumberForDailing(a0);
    }

    public void setCallStateToHold(int a0) {
        d.setCallStateToHold(a0);
    }

    public void setCallStateToResponseAndHold(int a0) {
        d.setCallStateToResponseAndHold(a0);
    }

    public void resumeCall(int a0) {
        d.resumeCall(a0);
    }

    public void clearMissedCallsCounter() {
        d.clearMissedCallsCounter();
    }

    public void clearCallStack(int a0) {
        d.clearCallStack(a0);
    }

    public void setHandsfreeAudioModeActive(boolean a0) {
        d.setHandsfreeAudioModeActive(a0);
    }
}
