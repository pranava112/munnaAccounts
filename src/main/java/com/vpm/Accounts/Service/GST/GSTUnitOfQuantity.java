package com.vpm.Accounts.Service.GST;

import java.util.Set;

public final class GSTUnitOfQuantity {
    private static final Set<String> CODES = Set.of(
            "BAG", "BAL", "BDL", "BKL", "BOU", "BOX", "BTL", "BUN", "CAN",
            "CBM", "CCM", "CMS", "CTN", "DOZ", "DRM", "GGK", "GMS", "GRS",
            "GYD", "KGS", "KLR", "KME", "LTR", "MLT", "MTR", "MTS", "NOS",
            "OTH", "PAC", "PCS", "PRS", "QTL", "ROL", "SET", "SQF", "SQM",
            "SQY", "TBS", "THD", "TON", "TUB", "UGS", "UNT", "YDS");

    private GSTUnitOfQuantity() {}

    public static String normalize(String value) {
        if (value == null || value.isBlank()) return null;
        String normalized = value.trim().toUpperCase(java.util.Locale.ROOT);
        if (!CODES.contains(normalized)) {
            throw new IllegalArgumentException("GST UQC must be a recognized three-letter GST unit code");
        }
        return normalized;
    }
}
