# Auto Split — Household Provisioning & Setup Guide

## 1. Supabase Backend Setup (Invite-Only, Zero Demo Data)

1. Create a Supabase project and apply the SQL migrations in order:
   - `supabase/migrations/001_initial_schema.sql`
   - `supabase/migrations/002_storage_and_invites.sql`
2. In **Supabase Dashboard → Authentication → Providers → Email**:
   - **Disable public signups** ("Allow new users to sign up" = OFF) so registration stays strictly invite-only.
   - Provision the three real roommates' user accounts via Supabase Auth Admin / Dashboard Invite, or create invite rows in `public.household_invites` after creating the `households` row.
3. Configure the household row (INR, `Asia/Kolkata`, `monthly_rent_per_person_paise = 550000`, `monthly_rent_total_paise = 1650000`, `member_capacity = 3`) and insert the three `memberships` (`sort_order` 0, 1, 2) for the three real `auth.users` IDs.

## 2. Android Client Configuration (`local.properties`)

Add only public client settings to `local.properties` (never commit `service_role` keys or signing passwords):

```properties
sdk.dir=/Users/your-user/Library/Android/sdk
SUPABASE_URL=https://your-project-ref.supabase.co
SUPABASE_ANON_KEY=your-public-anon-key
UPDATE_MANIFEST_URL=https://your-private-host/autosplit-manifest.json
```

## 3. Release Signing Configuration (`keystore.properties`)

Copy `keystore.properties.example` to `keystore.properties` (git-ignored) or export environment variables `AUTOSPLIT_STORE_FILE`, `AUTOSPLIT_STORE_PASSWORD`, `AUTOSPLIT_KEY_ALIAS`, `AUTOSPLIT_KEY_PASSWORD`:

```bash
./gradlew assembleRelease
```

Keep the exact same `applicationId` (`com.autosplit.app`) and release keystore across upgrades so Room data, DataStore sessions, and queued `WorkManager` operations survive intact.

## 4. Private Web Companion (`web/`)

Copy `web/.env.example` to `web/.env.local` with `VITE_SUPABASE_URL` and `VITE_SUPABASE_ANON_KEY`, then run:

```bash
cd web
npm install
npm run build
```
