package com.example.whatsapp.tenant;

public final class Tenants {

    private Tenants() {
    }

    public static Long currentCompanyId() {
        Long id = TenantContext.getCompanyId();
        return id != null ? id : TenantFilter.DEFAULT_COMPANY_ID;
    }
}
