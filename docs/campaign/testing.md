# Campaign testing

## Automated (H2)
```bash
cd whatsflow/apps/api
mvn test -Dtest=CampaignCamSuiteIT,WhatsFlowApplicationTests
```
Report: `target/campaign-test-report/CAMPAIGN-TEST-REPORT.md`

Covers CAM-001 … CAM-045 (CAM-015 manual, CAM-043 optional Postgres).

## Mock Meta
`whatsapp.provider=mock` (default in `application-test.yml`).

## Real Meta (manual)
See [meta-whatsapp.md](meta-whatsapp.md).
