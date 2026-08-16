# Campaign database

Flyway: `V7__campaign_platform_core.sql` (extends V3–V6 — does not duplicate customers/messages/conversations).

## New / extended tables
- campaigns (+ objective, schedule, counters, revenue, approval, idempotency)
- campaign_recipients (+ lifecycle timestamps, variant, execution, intent)
- campaign_variants, campaign_audiences, campaign_executions
- campaign_approvals, campaign_approval_history
- campaign_events, campaign_errors, campaign_follow_up_configs
- customer_segments, customer_segment_rules, customer_consents
- conversions
- leads (+ priority, values, converted_at)

## ER (simplified)

```mermaid
erDiagram
  Company ||--o{ Campaign : owns
  Campaign ||--o{ CampaignRecipient : has
  Campaign ||--o{ CampaignExecution : runs
  Campaign ||--o{ CampaignEvent : audits
  Customer ||--o{ CampaignRecipient : receives
  CampaignRecipient ||--o| Message : sends
  Customer ||--o{ Lead : generates
  Lead ||--o| Conversion : converts
  CustomerSegment ||--o{ CustomerSegmentRule : rules
```

## Verify metrics SQL

```sql
SELECT status, COUNT(*) FROM campaign_recipients WHERE campaign_id = ? GROUP BY status;
SELECT SUM(amount) FROM conversions WHERE campaign_id = ? AND deleted = false;
```
