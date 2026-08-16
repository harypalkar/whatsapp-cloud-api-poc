package com.whatsflow.campaign.dto;

import java.util.ArrayList;
import java.util.List;

public class CampaignValidationResult {
    private boolean valid = true;
    private final List<String> errors = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();
    private int totalAudience;
    private int validCount;
    private int invalidCount;
    private int duplicateCount;
    private int optedOutCount;
    private int blacklistedCount;
    private int eligibleCount;

    public void addError(String msg) {
        errors.add(msg);
        valid = false;
    }

    public void addWarning(String msg) {
        warnings.add(msg);
    }

    public boolean isValid() { return valid; }
    public List<String> getErrors() { return errors; }
    public List<String> getWarnings() { return warnings; }
    public int getTotalAudience() { return totalAudience; }
    public void setTotalAudience(int totalAudience) { this.totalAudience = totalAudience; }
    public int getValidCount() { return validCount; }
    public void setValidCount(int validCount) { this.validCount = validCount; }
    public int getInvalidCount() { return invalidCount; }
    public void setInvalidCount(int invalidCount) { this.invalidCount = invalidCount; }
    public int getDuplicateCount() { return duplicateCount; }
    public void setDuplicateCount(int duplicateCount) { this.duplicateCount = duplicateCount; }
    public int getOptedOutCount() { return optedOutCount; }
    public void setOptedOutCount(int optedOutCount) { this.optedOutCount = optedOutCount; }
    public int getBlacklistedCount() { return blacklistedCount; }
    public void setBlacklistedCount(int blacklistedCount) { this.blacklistedCount = blacklistedCount; }
    public int getEligibleCount() { return eligibleCount; }
    public void setEligibleCount(int eligibleCount) { this.eligibleCount = eligibleCount; }
}
