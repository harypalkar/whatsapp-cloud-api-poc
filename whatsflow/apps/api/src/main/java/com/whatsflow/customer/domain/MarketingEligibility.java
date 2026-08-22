package com.whatsflow.customer.domain;

public final class MarketingEligibility {
    public static final String ELIGIBLE = "ELIGIBLE";
    public static final String WAITING_FOR_ENGAGEMENT = "WAITING_FOR_ENGAGEMENT";
    public static final String TEMPORARILY_BLOCKED = "TEMPORARILY_BLOCKED";
    public static final String OPTED_OUT = "OPTED_OUT";

    public static final String ACTION_SEND = "SEND";
    public static final String ACTION_SKIP = "SKIP";

    public static final String META_DISCLAIMER =
            "Eligible for re-evaluation after configured cooldown; final delivery remains subject to Meta.";

    private MarketingEligibility() {}

    public static String normalize(String raw, boolean optedIn) {
        if (!optedIn) {
            return OPTED_OUT;
        }
        if (raw == null || raw.isBlank()) {
            return WAITING_FOR_ENGAGEMENT;
        }
        String v = raw.trim().toUpperCase();
        if (ELIGIBLE.equals(v) || "ENGAGED".equals(v)) {
            return ELIGIBLE;
        }
        if (WAITING_FOR_ENGAGEMENT.equals(v) || "WAITING".equals(v)) {
            return WAITING_FOR_ENGAGEMENT;
        }
        if (TEMPORARILY_BLOCKED.equals(v) || "TEMPORARILY_RESTRICTED".equals(v) || "MARKETING_RESTRICTED".equals(v)) {
            return TEMPORARILY_BLOCKED;
        }
        if (OPTED_OUT.equals(v)) {
            return OPTED_OUT;
        }
        return WAITING_FOR_ENGAGEMENT;
    }
}
