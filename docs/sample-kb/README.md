# Sample knowledge base (synthetic)

Demo content for the knowledge base (task 5.11). **Every policy, number, plan name and address here is made up** for the demo. None of it describes a real company. The topics match the demo tickets (`DemoDataSeeder`), so retrieval in Phase 6 has something relevant to find.

| File | Covers |
|---|---|
| `refunds-and-billing.md` | Refund window and timing, duplicate charges, invoices, billing address, cancellation |
| `shipping-and-delivery.md` | Countries and delivery times, tracking delays, damaged or wrong items |
| `account-security.md` | Password reset, account lockouts, two-factor codes, recovery codes |
| `app-troubleshooting.md` | App crashes after an update, empty CSV exports, report totals that don't match |
| `plans-and-features.md` | Plans and what they include, API access, discount codes, feature requests |
| `data-privacy.txt` | Where data is stored, the DPA, retention and deletion (plain text on purpose, to show TXT ingestion) |
| `escalation-guidelines.md` | For agents: what to escalate, to whom, and what to tell the customer |

Upload them as an admin (`POST /api/v1/knowledge/documents`, one file per request with a `title`). This README is not part of the corpus.
