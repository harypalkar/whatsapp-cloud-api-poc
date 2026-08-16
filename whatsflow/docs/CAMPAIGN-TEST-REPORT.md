# WhatsFlow Campaign Automated Test Report

- Started: 2026-08-14T18:54:41.718326500Z
- Finished: 2026-08-14T18:55:05.711291800Z
- Passed: **43**
- Failed: **0**
- Skipped/Disabled: **2**
- Total recorded: **45**

| ID | Test | Status | Detail |
|---|---|---|---|
| CAM-001 | CAM-001 Campaign CRUD | PASSED |  |
| CAM-002 | CAM-002 Campaign validation | PASSED |  |
| CAM-003 | CAM-003 Audience selection | PASSED |  |
| CAM-004 | CAM-004 Duplicate audience | PASSED |  |
| CAM-005 | CAM-005 Opt-out exclusion | PASSED |  |
| CAM-006 | CAM-006 Blacklist exclusion | PASSED |  |
| CAM-007 | CAM-007 Segmentation | PASSED |  |
| CAM-008 | CAM-008 Template validation | PASSED |  |
| CAM-009 | CAM-009 Template variable validation | PASSED |  |
| CAM-010 | CAM-010 Campaign preview | PASSED |  |
| CAM-011 | CAM-011 Immediate launch | PASSED |  |
| CAM-012 | CAM-012 Scheduled launch | PASSED |  |
| CAM-013 | CAM-013 Recurring launch | PASSED |  |
| CAM-014 | CAM-014 Mock WhatsApp send | PASSED |  |
| CAM-015 | CAM-015 Real Meta integration manual test | SKIPPED | Assumption failed: Manual: configure WHATSAPP_* env and run Meta profile — see docs/campaign/meta-whatsapp.md |
| CAM-016 | CAM-016 Delivered webhook | PASSED |  |
| CAM-017 | CAM-017 Read webhook | PASSED |  |
| CAM-018 | CAM-018 Failed webhook | PASSED |  |
| CAM-019 | CAM-019 Incoming customer reply | PASSED |  |
| CAM-020 | CAM-020 YES automation | PASSED |  |
| CAM-021 | CAM-021 Information automation | PASSED |  |
| CAM-022 | CAM-022 NOT_INTERESTED automation | PASSED |  |
| CAM-023 | CAM-023 No-reply follow-up | PASSED |  |
| CAM-024 | CAM-024 Human escalation | PASSED |  |
| CAM-025 | CAM-025 Lead creation | PASSED |  |
| CAM-026 | CAM-026 Lead conversion | PASSED |  |
| CAM-027 | CAM-027 Revenue tracking | PASSED |  |
| CAM-028 | CAM-028 Duplicate webhook | PASSED |  |
| CAM-029 | CAM-029 Duplicate campaign launch | PASSED |  |
| CAM-030 | CAM-030 Pause | PASSED |  |
| CAM-031 | CAM-031 Resume | PASSED |  |
| CAM-032 | CAM-032 Cancel | PASSED |  |
| CAM-033 | CAM-033 A/B testing | PASSED |  |
| CAM-034 | CAM-034 Campaign analytics | PASSED |  |
| CAM-035 | CAM-035 Customer analytics | PASSED |  |
| CAM-036 | CAM-036 Campaign timeline | PASSED |  |
| CAM-037 | CAM-037 Customer 360 | PASSED |  |
| CAM-038 | CAM-038 Tenant isolation | PASSED |  |
| CAM-039 | CAM-039 RBAC | PASSED |  |
| CAM-040 | CAM-040 Idempotency | PASSED |  |
| CAM-041 | CAM-041 Backend restart recovery | PASSED |  |
| CAM-042 | CAM-042 H2 integration | PASSED |  |
| CAM-043 | CAM-043 PostgreSQL integration | SKIPPED | Assumption failed: Set POSTGRES_TEST=1 with Testcontainers/Postgres to enable |
| CAM-044 | CAM-044 Meta API mock | PASSED |  |
| CAM-045 | CAM-045 Complete 3-customer E2E demo | PASSED |  |
