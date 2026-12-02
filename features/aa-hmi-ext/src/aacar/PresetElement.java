package aacar;

import de.vw.mib.bap.mqbab2.common.api.phone.datatypes.iterator.elements.PhoneDialedCallsElement;
import de.vw.mib.bap.mqbab2.common.api.phone.datatypes.iterator.elements.PhoneMissedCallsElement;
import de.vw.mib.bap.mqbab2.common.api.phone.datatypes.iterator.elements.PhoneMixedCallsElement;
import de.vw.mib.bap.mqbab2.common.api.phone.datatypes.iterator.elements.PhonePresetsElement;
import de.vw.mib.bap.mqbab2.common.api.phone.datatypes.iterator.elements.PhoneReceivedCallsElement;

/**
 * One line of the vehicle value list in the cluster phone menu (BAP
 * FavoriteList). The entry id stays fixed per line, so the OEM delta logic
 * only sends a changed-array for lines whose text changed. The same object
 * also serves the call lists (combined, missed, dialed, received): name and
 * marker number, no date/time (0).
 */
final class PresetElement implements PhonePresetsElement, PhoneMixedCallsElement, PhoneMissedCallsElement,
    PhoneDialedCallsElement, PhoneReceivedCallsElement {
    static final long ID_BASE = 0x7AAC0000L;
    final long id;
    final String name, number;

    PresetElement(int line, String name, String number) {
        this.id = ID_BASE + line;
        this.name = name;
        this.number = number;
    }

    public long getPhonePresetEntryId() {
        return id;
    }

    public int getPhonePresetNumberType() {
        return 0;
    }

    public String getPhonePresetName() {
        return name;
    }

    public String getPhonePresetNumber() {
        return number;
    }

    public boolean isPhonePresetEmpty() {
        return false;
    }

    public long getMixedCallEntryId() { return id; }
    public String getMixedCallContactName() { return name; }
    public String getMixedCallTelNumber() { return number; }
    public int getMixedCallNumberType() { return 0; }
    public int getMixedCallDay() { return 0; }
    public int getMixedCallMonth() { return 0; }
    public int getMixedCallYear() { return 0; }
    public int getMixedCallHour() { return 0; }
    public int getMixedCallMinute() { return 0; }
    public int getMixedCallSecond() { return 0; }
    public long getMissedCallEntryId() { return id; }
    public String getMissedCallContactName() { return name; }
    public String getMissedCallTelNumber() { return number; }
    public int getMissedCallNumberType() { return 0; }
    public int getMissedCallDay() { return 0; }
    public int getMissedCallMonth() { return 0; }
    public int getMissedCallYear() { return 0; }
    public int getMissedCallHour() { return 0; }
    public int getMissedCallMinute() { return 0; }
    public int getMissedCallSecond() { return 0; }
    public long getDialedCallEntryId() { return id; }
    public String getDialedCallContactName() { return name; }
    public String getDialedCallTelNumber() { return number; }
    public int getDialedCallNumberType() { return 0; }
    public int getDialedCallDay() { return 0; }
    public int getDialedCallMonth() { return 0; }
    public int getDialedCallYear() { return 0; }
    public int getDialedCallHour() { return 0; }
    public int getDialedCallMinute() { return 0; }
    public int getDialedCallSecond() { return 0; }
    public long getReceivedCallEntryId() { return id; }
    public String getReceivedCallContactName() { return name; }
    public String getReceivedCallTelNumber() { return number; }
    public int getReceivedCallNumberType() { return 0; }
    public int getReceivedCallDay() { return 0; }
    public int getReceivedCallMonth() { return 0; }
    public int getReceivedCallYear() { return 0; }
    public int getReceivedCallHour() { return 0; }
    public int getReceivedCallMinute() { return 0; }
    public int getReceivedCallSecond() { return 0; }
    /** Combined list icon (BAP callMode): 0 other, 1 missed (red), 2 received, 3 dialed. */
    static volatile int icon = 0;

    public int getMixedCallCallType() { return icon; }
}
