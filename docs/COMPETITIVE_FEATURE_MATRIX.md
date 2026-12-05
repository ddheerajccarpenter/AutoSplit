# Auto Split — Pre-Feature Codebase Audit & Competitive Feature Matrix

## 1. Current Codebase Audit (Baseline `v1.56`, `versionCode = 156`)

### Build Variant, Signing, and Environment Configuration
- **Android Build Variants (`app/build.gradle.kts`)**:
  - `debug`: `applicationId = com.autosplit.app`, `IS_DEBUG_BUILD = true`, `app_name = "Auto Split (Debug)"`.
  - `release`: `applicationId = com.autosplit.app`, `IS_DEBUG_BUILD = false`, `app_name = "Auto Split"`, signed with `keystore.properties` (`signingConfigs.release`).
  - **Root APK (`AutoSplit-v1.56.apk`)**: Verified via `apksigner verify --print-certs` as **signed `release` build** (`CN=Auto Split, OU=Mobile, O=AutoSplit, L=India, ST=India, C=IN`).
- **Environment Configuration (`.env`, `local.properties`, `web/.env.local`)**:
  - Root `.env` contains `SUPABASE_URL`, `SUPABASE_ANON_KEY`, `UPDATE_MANIFEST_URL`, and `SERVICE_ROLE_KEY`.
  - `app/build.gradle.kts` (`clientPropOrEnv`) reads **only** `SUPABASE_URL`, `SUPABASE_ANON_KEY`, and `UPDATE_MANIFEST_URL` into `BuildConfig`; `SERVICE_ROLE_KEY` is strictly excluded from `BuildConfig` and the APK. `CASHFREE_APP_ID` and `CASHFREE_ENVIRONMENT` are empty strings.
  - `local.properties` holds `sdk.dir` only.
  - `web/.env.local` holds `VITE_SUPABASE_URL` and `VITE_SUPABASE_ANON_KEY`.

### Real End-to-End Code Path Trace
1. **Sign-in**:
   - **Android**: `OnboardingScreen` (`ui/onboarding/OnboardingScreen.kt`) → `AutoSplitRepository.signInWithEmail()` (`data/repository/AutoSplitRepository.kt`) → `SupabaseRemoteClient.signInWithEmail()` (`data/remote/SupabaseHttpClient.kt`, `POST /auth/v1/token?grant_type=password`). Resolves `household_id` via `GET /rest/v1/memberships?user_id=eq.<uid>&select=household_id&limit=1`, fetches full snapshot via `fetchHouseholdLedger()`, reconciles Room DB (`AutoSplitDatabase`, v4), saves `SessionPreferences` DataStore, drains pending offline ops for that user, and pulls incremental expenses.
   - **Audit finding (gap vs §2)**: `OnboardingScreen.kt` still renders a `LOCAL_PROVISIONING` branch when `!repository.isRemoteConfigured`, and `HomeScreen.kt` renders a `DEBUG` badge when `BuildConfig.IS_DEBUG_BUILD` is true. Both must be removed from user-facing journeys.
   - **Web**: `web/src/App.tsx` uses `supabase.auth.signInWithPassword` and loads `memberships` → `households`, `memberships`, `profiles`, `payment_details`, `expenses`, `settlements`, `monthly_rent_status`.
2. **Household membership**:
   - Invite-only in Supabase (`001_initial_schema.sql`): `households` (`member_capacity = 3`, `monthly_rent_per_person_paise = 550000`, `monthly_rent_total_paise = 1650000`), `memberships`, `household_invites` (`claim_household_invite(p_code)` RPC). RLS `is_household_member(household_id)` scopes all reads/writes.
3. **Adding an offline expense**:
   - **Android**: `FloatingAddExpenseButton` / launcher shortcut `ACTION_ADD_EXPENSE` / `RememberForegroundShakeDetector` → `AddExpenseScreen` → `AutoSplitViewModel.saveExpense` → `AutoSplitRepository.saveExpense` → `PaiseMath.splitEquallyInPaise` (deterministic sorted member IDs + remainder distribution) → `AutoSplitDao.saveExpenseWithQueueAtomic` inserts `ExpenseEntity` (`WAITING_TO_SYNC`), `ExpenseShareEntity` rows, and `QueuedOperationEntity` (`CREATE_EXPENSE`) in one Room transaction, idempotent on `(ownerUserId, clientOperationId)`. Calls `processSingleOperationIfOnline`; if offline/failed, schedules `SyncWorker.enqueue` (`WorkManager` with `NetworkType.CONNECTED` and exponential backoff).
4. **Synchronization**:
   - **Android**: `SyncWorker` + `ConnectivityManager.NetworkCallback` + `ON_RESUME` lifecycle + `SupabaseRealtimeClient` WebSocket (`postgres_changes` on `expenses`) trigger `drainQueueInternal(expectedUserId)` (strictly scoped to `originatingUserId == signedInMemberId`), then `pullIncrementalExpenses` via `pull_household_expenses_since` RPC (`sync_seq` cursor stored in `sync_cursors_v3`, soft-delete tombstones via `004_expense_delete_lifecycle.sql`). Failed refresh preserves cached Room rows and shows `SyncBannerState.Error` / `AuthExpired`.
   - **Web**: Subscribes to `postgres_changes` on `expenses`, `window.online`, and `visibilitychange`.
5. **Editing an expense from Activity**:
   - **Android**: `ActivityScreen` → tap card → `PurchaseDetailScreen` (`purchase_detail/{expenseId}`) → `Edit purchase` → `AddExpenseScreen` (`edit_expense/{expenseId}`), OR tap nested edit icon directly → `edit_expense/{expenseId}`. Back from `edit_expense` pops back to `purchase_detail` (with `PredictiveBackHandler` discard guard when dirty); Back again pops to `Activity` with `rememberLazyListState` and `rememberSaveable` filters preserved. Authorized to `recorded_by_user_id == auth.uid()` in Room + `edit_expense_atomic` RPC with optimistic `version` check and `expense_edit_history`.
6. **Calculating a balance**:
   - **Android**: `LedgerCalculator.computeBalances()` & `computeCounterpartyDetail()` (`domain/LedgerCalculator.kt`). Single-payer pairwise net balances from active `expenses` + `CONFIRMED` `repayments` only. `AWAITING_CONFIRMATION`, `NOT_RECEIVED`, and `FAILED` repayments never reduce balances.
   - **Web**: `computeBalances()` in `web/src/lib/paise.ts` uses the identical pairwise net balance algorithm and `CONFIRMED`-only rule.
7. **Confirming a repayment**:
   - **Android**: `BalancesScreen` → tap counterparty → optional `upi://pay` deep-link chooser → explicit `"I've paid"` button → `reportUpiSettlementPaid()` (`AWAITING_CONFIRMATION`) → `report_settlement_atomic`. Returning from external UPI app never auto-confirms. Only recipient (`toMemberId == signedInMemberId`) sees `"Received"` / `"Confirm received"` and `"Not received"` in Balances or Activity sheet → `confirmSettlementReceipt()` → `confirm_settlement_atomic` (idempotent).
   - **Audit finding (gap vs §2 on Web)**: `web/src/App.tsx` still defaults `period` to `'MONTH'` instead of `'DAY'` and renders a `Monthly rent` card on Home instead of moving rent to a dedicated Bills area.

---

## 2. Official Competitor References & Documented Claims

References inspected:
1. India Android listing: `https://play.google.com/store/apps/details?id=com.bsquare.splitkaro&gl=IN`
2. India plans: `https://www.splitkaro.com/pricing`
3. Premium details: `https://www.splitkaro.com/faq/premium`
4. Product features: `https://www.splitkaro.com/features`
5. Workflow details: `https://www.splitkaro.com/faq`
6. Integration availability: `https://www.splitkaro.com/connectors`

### Conflicting or Ambiguous Competitor Claims Recorded Verbatim
- **Priority human support**: `pricing` comparison table lists `Support: Priority` under both Free and Premium, whereas `pricing` Premium card and `faq/premium` list `Priority support (real humans)` as a Premium-exclusive benefit.
- **UPI auto-import vs UPI share**: `pricing` Free card claims `UPI + card auto-import` and table ticks `UPI auto-import` + `Automated expense addition` for Free, while `Add an expense straight from UPI` is `Limited` on Free vs `Unlimited` on Premium (`faq/premium` item 8 lists `Unlimited UPI share` as Premium without publishing a Free numeric cap).
- **Receipt OCR quota**: `pricing` states `Limited` on Free without a count; `faq/premium` states `Free covers 3 a month`.
- **Online order auto-fetch**: `pricing` & `features` list 5 providers (`Swiggy, Zomato, Blinkit, Zepto & Instamart`), whereas `faq/premium` item 7 lists 4 (`Swiggy, Blinkit, Zepto, Zomato`) and omits Instamart; Free quota is `Limited` without a published numeric cap.
- **Dark mode**: `pricing` & `faq/premium` list `Dark mode` as Premium-only (`—` on Free), while a Play Store developer reply (Oct 13, 2026) says "Dark Mode, Group Archiving, Income are LIVE!" without specifying tier.
- **Split mode count**: `pricing` says `All 6 split modes`; `features` says `Five split modes (equal, shares, exact, %, items)` while mentioning `by room` in prose.
- **Pricing figures**: `pricing` lists Premium `₹149/month` ("Yearly save 75%") and Business `₹149/month` ("normally lists at ₹1,500 a year" even though `₹149 × 12 = ₹1,788`); `faq/premium` states early-adopter pricing starts from `₹37.5 / $1.25 per month`.
- **Search & Exports**: `faq/premium` says Expense Search lives on the "Bills" page while Play Store markets `AI search (Premium)`; Play Store mentions `PDF exports` under Premium while `pricing`/`faq/premium` list only `CSV export`.
- **Order credentials**: `faq` states Splitkaro does not store vendor login credentials for Swiggy/Zomato/Blinkit/Zepto, without documenting public OAuth/partner API agreements.

---

## 3. Compact Competitive Feature Matrix

Status legend: `Done`, `Partial`, `Missing`, `Blocked (External)`, `Commercial/Owner Decision`.
All consumer features in our private build are enabled for all 3 roommates without paywalls, daily caps, or fake premium buttons.

| Feature | Competitor source & India tier | Current Auto Split entry point | Gap | Acceptance test | Status |
| --- | --- | --- | --- | --- | --- |
| Clean invite-only sign-in & no dev/local-setup UI | Play Store / FAQ (`Free`) | `OnboardingScreen`, `HomeScreen` | Remove `LOCAL_PROVISIONING` from user onboarding and `DEBUG` badge from Home | Signed-in member reaches household directly; no dev/demo UI | `Partial` |
| Home opens on Day; rent in dedicated Bills area | `features` / `faq` (`Free` home setup) | `HomeScreen` (`DAY`), Web (`MONTH` + rent on Home) | Add dedicated `Bills` screen; remove rent from Web Home & default Web to `DAY` | Home shows Day overview (`₹5,500`/`₹16,500` only in Bills) | `Partial` |
| Zero demo data / offline-first single-copy sync | Core ledger integrity | `AutoSplitRepository`, `SyncWorker`, `SupabaseRemoteClient` | Extend sync/schema for new entities (multi-payer, items, bills, groups, pools) | Offline save → kill → reconnect → 1 row on Android & Web | `Done` (core) |
| Equal 3-way split (quick default: desc + amount) | `pricing` / `features` (`Free`) | `AddExpenseScreen` (`+` FAB / Shake / Shortcut) | Keep 2-field fast path when adding advanced "Split options" | A buys ₹90 milk for 3 → A's share ₹30, receives ₹60 | `Done` |
| Exact-amount, percentage, weighted-share splits | `pricing` / `features` (`Free`: 5–6 modes) | `AddExpenseScreen` (equal only) | Add "Split options" with Exact, %, Shares, Room rules + live preview | Integer paise shares sum exactly to bill total on Android & Web | `Missing` |
| Participant exclusions | `features` (`Free`) | `AddExpenseScreen` ("Split between" chips) | Keep quick chips & integrate exclusions with all split modes | Exclude 1 roommate → split among remaining 2 exactly | `Done` |
| Multiple payers on one bill | `features` (`Free`) | `AddExpenseScreen` (single `payerId`) | Support `payers: Map<String, Long>` summing to total + DB/RPC/Web | A pays ₹200 + B pays ₹130 on ₹330 bill → B owes A ₹2 | `Missing` |
| Item-wise split (qty, shared items, tax/discount/delivery/tip) | `features` (`Free` manual; `limited Free` OCR/fetch) | None | Add itemised builder + proportional tax/delivery/discount/tip & preview | ₹180 (A) + ₹120 (B) + ₹30 delivery → ₹198, ₹132, ₹0 | `Missing` |
| Reusable room-based allocation rules | `features` (`Free`) | None | Save/apply room allocation presets (ratios/participants) per group | Apply saved room rule to pre-fill shares in Add Expense | `Missing` |
| Balances: who owes whom, partial/full repayments | `pricing` / `features` (`Free`) | `BalancesScreen` | Keep cash + UPI (`UPI_MANUAL`) explicit; never auto-confirm on return | Partial ₹50 of ₹100 reduces balance only after recipient confirms | `Done` |
| "Why this amount?" linked breakdown | `features` Balance Assistant (`unknown` tier) | `BalancesScreen` counterparty sheet (expenses only) | Link expenses & confirmed transfers to Purchase Detail + multi-payer math | Tap counterparty → inspect linked expenses & transfers | `Partial` |
| Optional group debt simplification | `pricing` / `features` (`Free`: basic debt simplification) | None (pairwise only) | Add toggleable min-transfers plan preserving net balances & raw history | Toggle simplify on 3-way cycle → minimal transfer plan shown | `Missing` |
| UPI share text/screenshot capture (`ACTION_SEND`) | `pricing` / `faq/premium` (`limited Free` / `Premium`) | None | Android share-target receiver + OCR/text draft; Purchase vs Repayment toggle | Share UPI payment text/image → editable draft (never auto-confirms) | `Missing` |
| Receipt photo / gallery OCR + item reconciliation | `pricing` (`limited Free` 3/mo) / `faq/premium` (`Premium`) | None | Camera/gallery picker + on-device ML Kit OCR + diff warning if sum ≠ total | Scan receipt → uncertain fields flagged, mismatch shown before save | `Missing` |
| Bank / card / UPI statement import (CSV, PDF w/ password) | `connectors` (`Live`) / `features` (`Free`) | None | Import CSV/TSV/TXT & PDF (incl. encrypted PDF without saving password) | Preview debits/credits/transfers, approve into private inbox | `Missing` |
| Swiggy/Zomato/Blinkit/Zepto/Instamart share/file import | `pricing` (`limited Free` / `Premium` 4–5 apps) | None | Parse shared/downloaded invoice PDF/HTML/text into itemised split draft | Share/select Swiggy/Blinkit invoice → line items + taxes parsed | `Missing` |
| Direct vendor auto-fetch (Swiggy, Zomato, Blinkit, Zepto, Instamart) | `faq` / `pricing` (`limited Free` / `Premium`) | None | No verified public vendor OAuth/API; label direct connector blocked | UI clearly labels direct fetch unavailable; share/file fallback works | `Blocked (External)` |
| Bank/UPI SMS auto-tracking (Android) | `connectors` (`Live`) / `features` (`Free`) | None | Google Play restricts `READ_SMS`; ship manual/pasted SMS & share fallback | Paste/share bank SMS alert → draft without `READ_SMS` permission | `Blocked (External)` / `Missing` |
| Email receipt ingestion (Gmail / forwarding) | `connectors` (`Beta`) | None | Requires Gmail OAuth / inbound mail server; ship `.eml`/text share fallback | Direct inbox sync labeled blocked; share/file import works | `Blocked (External)` |
| Automation rules (merchant, source, amount) | `features` (`Free` / `unknown`) | None | Opt-in rules engine for category & group suggestion + undo/disable | Rule matches merchant → suggests category/group with preview & undo | `Missing` |
| Cross-source duplicate detection (receipt, UPI, statement) | `connectors` (`Live` dedupe) | None | Match candidate duplicates by amount/date/merchant; link evidence or keep | Share screenshot + import statement → link to 1 purchase or keep 2 | `Missing` |
| Recurring bills & rent cadence (1st–5th, 1st/3rd/5th) | `features` / `faq` (`limited Free` / `Premium`) | `RentReminderManager` + `AccountScreen` | Dedicated Bills area; custom recurring bills; reminder-only vs auto-expense | Pay ₹5,500 rent → reminders stop for payer; Home stays Day | `Partial` |
| Multiple group types (Home, Personal, Couple, Trip, General) | `pricing` / `features` (`Free`) | Single `households` model | Support multi-group contexts, invites, collections, chat, notes, photos | Create Trip/Couple/Personal groups alongside 3-person room | `Missing` |
| Household meal polls (kitchen headcount) | `features` / Play Store (`Free`) | None | Daily Breakfast/Lunch/Dinner attendance poll per member; zero ledger impact | Members vote meals → headcount updates, balances unchanged | `Missing` |
| Trip pools & multi-currency trips | `features` / Play Store (`Free`) | None | Pool deposits (transfer ≠ spend), pool expenses, remaining pot, FX rate | 3×₹500 pool, ₹600 spend → ₹900 left, ₹600 trip spend | `Missing` |
| Personal finance (income, money flow, monthly/category budgets) | `faq/premium` (`Free` personal; `Premium` budgets?) | None | Private income by account, money in/out, monthly & category budgets | Roommate cannot view salary, private bank rows, or receipts | `Missing` |
| Splitwise group CSV migration | `features` / Play Store (`Free`) | None | CSV parser, member mapping, preview, dedupe, opening-balance labeling | Import Splitwise CSV → mapped preview & reconciled ledger | `Missing` |
| Expense search & natural-language query filters | `pricing` / `faq/premium` (`Premium`) / Play Store (`AI search`) | None | Search text/merchant/person/group/amount/category/date + NL filter parser | Query "groceries I paid for last month" → editable filter chips | `Missing` |
| Custom categories, analytics charts & table views | `pricing` / `faq/premium` (`limited Free` / `Premium`) | None | Custom categories, spend vs share vs paid vs repaid, clickable charts & tables | Tap chart bar/category → inspect underlying ledger rows | `Missing` |
| CSV & readable PDF exports | `pricing` / `faq/premium` (`Premium` CSV) / Play Store (`PDF`) | None | Export selected group & date range to CSV & `PdfDocument` PDF | Exported totals reconcile exactly with filtered on-screen ledger | `Missing` |
| Dark mode | `pricing` (`Premium`) vs Play Store reply (`LIVE`) | `SessionPreferences` + `AutoSplitTheme` + `AccountScreen` | Already available to all private users; keep in new screens too | Toggle Dark/Light → persists across restart and new screens | `Done` |
| Business workflows (roles, reimbursement approval/pay, GST) | `pricing` (`Business ₹149/mo`) | None | Out of household UI; tracked separately as commercial/owner scope | Documented separately; household UI stays focused | `Commercial/Owner Decision` |
| Commercial features (subscriptions, referral cash, human support) | `pricing` / `faq/premium` (`Premium` / `Business`) | None | Never add paywalls, ads, referral payouts, or fake support buttons | Zero paywalls/caps/fake premium buttons in app | `Commercial/Owner Decision` |
| Assistant MCP / automatic settlement verification | `connectors` (`Coming soon`) / `CashfreePaymentGateway` | `UnconfiguredCashfreePaymentGateway` | MCP server & Cashfree gateway require external credentials/agreements | Marked blocked externally; manual UPI + confirmation intact | `Blocked (External)` |
