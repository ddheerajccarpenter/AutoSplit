# Auto Split — Household Provisioning & Setup Guide

## 1. Supabase Backend Setup (Invite-Only, Zero Demo Data)

1. Open your Supabase project (`SUPABASE_URL` in `.env`) → **SQL Editor**.
2. Run the three migrations **in exact order**:
   1. [`supabase/migrations/001_initial_schema.sql`](../supabase/migrations/001_initial_schema.sql)
   2. [`supabase/migrations/002_storage_and_invites.sql`](../supabase/migrations/002_storage_and_invites.sql)
   3. [`supabase/migrations/003_phase3_sync_feed.sql`](../supabase/migrations/003_phase3_sync_feed.sql)
3. In **Supabase Dashboard → Authentication → Providers → Email**:
   - **Disable public signups** ("Allow new users to sign up" = OFF) so registration stays strictly invite-only.
   - Invite or create the 3 real roommate accounts in **Authentication → Users** (copy each user's UUID).
4. Create the single 3-person household and link the 3 real accounts in **SQL Editor**:

```sql
-- 1) Create the household and capture its UUID
insert into public.households (
    name,
    currency,
    timezone,
    member_capacity,
    monthly_rent_per_person_paise,
    monthly_rent_total_paise
) values (
    'Flat 402',      -- replace with your flat/room name
    'INR',
    'Asia/Kolkata',
    3,
    550000,          -- ₹5,500 per person
    1650000          -- ₹16,500 room total
)
returning id;

-- 2) Insert profiles and memberships for your 3 real auth.users UUIDs
-- Replace <HOUSEHOLD_UUID>, <USER_1_UUID>, <USER_2_UUID>, <USER_3_UUID>, names, and emails.
insert into public.profiles (user_id, display_name, email) values
    ('<USER_1_UUID>'::uuid, 'Roommate 1', 'user1@example.com'),
    ('<USER_2_UUID>'::uuid, 'Roommate 2', 'user2@example.com'),
    ('<USER_3_UUID>'::uuid, 'Roommate 3', 'user3@example.com')
on conflict (user_id) do update
set display_name = excluded.display_name,
    email = excluded.email;

insert into public.memberships (household_id, user_id, sort_order) values
    ('<HOUSEHOLD_UUID>'::uuid, '<USER_1_UUID>'::uuid, 0),
    ('<HOUSEHOLD_UUID>'::uuid, '<USER_2_UUID>'::uuid, 1),
    ('<HOUSEHOLD_UUID>'::uuid, '<USER_3_UUID>'::uuid, 2)
on conflict (household_id, user_id) do nothing;
```

Alternatively, after creating the `households` row, you can insert rows into `public.household_invites` (`code`, `household_id`, `invited_email`, `sort_order`, `expires_at`) and let each signed-in user claim their invite via `claim_household_invite(p_code)` from the Android or Web client.

## 2. Environment Files & Secrets Hygiene

- **Root `.env`** (git-ignored): holds `SUPABASE_URL`, `SUPABASE_ANON_KEY`, optional `UPDATE_MANIFEST_URL`, and optionally admin-only `SERVICE_ROLE_KEY`.
- **Android client**: reads ONLY `SUPABASE_URL`, `SUPABASE_ANON_KEY`, and `UPDATE_MANIFEST_URL` from `local.properties`, root `.env`, or `AUTOSPLIT_*` environment variables. `SERVICE_ROLE_KEY` is never placed in `BuildConfig` or the APK.
- **Web companion (`web/.env.local`, git-ignored)**: contains ONLY `VITE_SUPABASE_URL` and `VITE_SUPABASE_ANON_KEY`.

## 3. Release Signing Configuration (`keystore.properties`)

Copy `keystore.properties.example` to `keystore.properties` (git-ignored) or export environment variables `AUTOSPLIT_STORE_FILE`, `AUTOSPLIT_STORE_PASSWORD`, `AUTOSPLIT_KEY_ALIAS`, `AUTOSPLIT_KEY_PASSWORD`:

```bash
./gradlew assembleRelease
```

Keep the exact same `applicationId` (`com.autosplit.app`) and release keystore across upgrades so Room data (`MIGRATION_1_2`, `MIGRATION_2_3`), DataStore sessions, and queued `WorkManager` operations survive intact.

## 4. Private Web Companion (`web/`)

```bash
cd web
npm install
npm test
npm run build
```
