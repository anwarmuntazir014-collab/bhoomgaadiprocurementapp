package com.example.domain.model

enum class UserRole(val label: String, val hindiLabel: String) {
    ADMIN("Admin", "एडमिन"),
    OFFICER("Procurement Officer", "खरीद अधिकारी");

    fun labelFor(language: AppLanguage): String =
        if (language == AppLanguage.HINDI) hindiLabel else label
}

enum class AuthSource(val label: String, val hindiLabel: String) {
    LOCAL("Local", "लोकल"),
    SHEET("Google Sheet", "गूगल शीट");

    fun labelFor(language: AppLanguage): String =
        if (language == AppLanguage.HINDI) hindiLabel else label
}

enum class AppLanguage(val code: String, val displayLabel: String) {
    ENGLISH("en", "EN"),
    HINDI("hi", "हिं")
}

enum class MembershipStatus(val label: String, val hindiLabel: String) {
    MEMBER("Member", "सदस्य"),
    NON_MEMBER("Non-Member", "गैर-सदस्य");

    fun labelFor(language: AppLanguage): String =
        if (language == AppLanguage.HINDI) hindiLabel else label
}

enum class MembershipPaymentMode(val label: String, val hindiLabel: String) {
    CASH("Cash", "नकद"),
    DEDUCT_FROM_PRODUCE("Deduct from Produce", "उपज से कटौती");

    fun labelFor(language: AppLanguage): String =
        if (language == AppLanguage.HINDI) hindiLabel else label
}

enum class BankAccountType(val label: String, val hindiLabel: String) {
    OWN("Farmer's Own Account", "किसान का अपना खाता"),
    RELATIVE("Relative's Account", "रिश्तेदार का खाता"),
    NONE("No Bank Account", "बैंक खाता नहीं");

    fun labelFor(language: AppLanguage): String =
        if (language == AppLanguage.HINDI) hindiLabel else label
}

enum class RelativeRelationship(val label: String, val hindiLabel: String) {
    SON("Son", "पुत्र"),
    DAUGHTER("Daughter", "पुत्री"),
    WIFE("Wife", "पत्नी"),
    HUSBAND("Husband", "पति"),
    BROTHER("Brother", "भाई"),
    SISTER("Sister", "बहन"),
    FATHER("Father", "पिता"),
    MOTHER("Mother", "माता"),
    OTHER("Other", "अन्य");

    fun labelFor(language: AppLanguage): String =
        if (language == AppLanguage.HINDI) hindiLabel else label
}

enum class RecordStatus(val label: String, val hindiLabel: String) {
    ACTIVE("Active", "सक्रिय"),
    INACTIVE("Inactive", "निष्क्रिय");

    fun labelFor(language: AppLanguage): String =
        if (language == AppLanguage.HINDI) hindiLabel else label
}

enum class BillStatus(val label: String, val hindiLabel: String) {
    CONFIRMED("Finalized", "अंतिम / पक्का"),
    CANCELLED("Cancelled/Void", "रद्द / अमान्य");

    fun labelFor(language: AppLanguage): String =
        if (language == AppLanguage.HINDI) hindiLabel else label
}

enum class CancellationReason(val label: String, val hindiLabel: String) {
    INCORRECT_WEIGHT("Incorrect Weight", "गलत वज़न"),
    INCORRECT_PRODUCT("Incorrect Product", "गलत उपज"),
    INCORRECT_RATE("Incorrect Rate", "गलत दर"),
    WRONG_FARMER("Wrong Farmer", "गलत किसान"),
    DUPLICATE_BILL("Duplicate Bill", "डुप्लीकेट बिल"),
    OTHER("Other", "अन्य");

    fun labelFor(language: AppLanguage): String =
        if (language == AppLanguage.HINDI) hindiLabel else label
}

enum class SyncStatus {
    PENDING,
    SYNCED,
    FAILED
}

enum class DriveUploadStatus(val label: String, val hindiLabel: String) {
    PENDING("Pending", "लंबित"),
    UPLOADED("Uploaded", "अपलोड हो गया"),
    FAILED("Failed", "विफल");

    fun labelFor(language: AppLanguage): String =
        if (language == AppLanguage.HINDI) hindiLabel else label
}

enum class AuditActionType(val label: String, val hindiLabel: String) {
    FARMER_ADDED("Farmer Registered", "किसान पंजीकृत"),
    FARMER_UPDATED("Farmer Profile Updated", "किसान विवरण अपडेट"),
    BANK_DETAILS_UPDATED("Bank Details Updated", "बैंक विवरण अपडेट"),
    FARMERS_IMPORTED("Excel Master Imported", "एक्सेल मास्टर इम्पोर्ट"),
    BILL_CREATED("Bill Created", "बिल बनाया गया"),
    BILL_EDITED("Bill Edited / Revised", "बिल संशोधित"),
    BILL_CANCELLED("Bill Cancelled/Voided", "बिल रद्द / वॉयड"),
    USER_MANAGED("User Account Updated", "यूज़र खाता अपडेट"),
    MASTERS_SYNCED("Dropdown Lists Synced", "ड्रॉपडाउन सूची सिंक हुई");

    fun labelFor(language: AppLanguage): String =
        if (language == AppLanguage.HINDI) hindiLabel else label
}
