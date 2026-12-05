-- Auto Split — Migration 007: Groups, Recurring Bills, Meal Polls, Trip Pools, Multi-Currency, Private Personal Ledger
-- Target: Supabase PostgreSQL 15+ (Run after 001..006)

-- 1. Extend expenses with group/collection/multi-currency metadata
alter table public.expenses
    add column if not exists group_id uuid,
    add column if not exists collection_name text,
    add column if not exists currency_code text not null default 'INR',
    add column if not exists original_amount_minor bigint,
    add column if not exists fx_rate_micros bigint;

-- 2. Groups inside or alongside a household
create table if not exists public.groups (
    id uuid primary key default gen_random_uuid(),
    household_id uuid not null references public.households(id) on delete cascade,
    name text not null check (char_length(trim(name)) > 0),
    type text not null check (type in ('HOUSEHOLD', 'PERSONAL', 'COUPLE', 'TRIP', 'GENERAL')),
    invite_code text,
    created_by_user_id uuid not null references auth.users(id),
    member_ids uuid[] not null default '{}',
    member_roles_json jsonb not null default '{}'::jsonb,
    collections_json jsonb not null default '[]'::jsonb,
    created_at timestamptz not null default now()
);
alter table public.groups enable row level security;
create policy groups_household_all on public.groups
    for all using (public.is_household_member(household_id))
    with check (public.is_household_member(household_id));

-- 3. Group discussion thread
create table if not exists public.group_messages (
    id uuid primary key default gen_random_uuid(),
    household_id uuid not null references public.households(id) on delete cascade,
    group_id uuid not null references public.groups(id) on delete cascade,
    sender_user_id uuid not null references auth.users(id),
    sender_name text not null,
    body text not null check (char_length(trim(body)) > 0),
    collection_tag text,
    created_at timestamptz not null default now()
);
alter table public.group_messages enable row level security;
create policy group_messages_household_all on public.group_messages
    for all using (public.is_household_member(household_id))
    with check (public.is_household_member(household_id));

-- 4. Recurring bills & idempotent occurrences
create table if not exists public.recurring_bills (
    id uuid primary key default gen_random_uuid(),
    household_id uuid not null references public.households(id) on delete cascade,
    title text not null,
    category text not null default 'Utilities',
    amount_paise bigint not null check (amount_paise > 0),
    cadence text not null check (cadence in ('MONTHLY', 'WEEKLY', 'CUSTOM_DAYS')),
    custom_interval_days integer not null default 30,
    next_due_date date not null,
    action_mode text not null check (action_mode in ('REMINDER_ONLY', 'AUTO_CREATE_EXPENSE')),
    paid_by_member_id uuid not null references auth.users(id),
    participant_ids uuid[] not null default '{}',
    reminder_days_csv text not null default '1,3,5',
    reminders_enabled boolean not null default true,
    created_at timestamptz not null default now()
);
alter table public.recurring_bills enable row level security;
create policy recurring_bills_household_all on public.recurring_bills
    for all using (public.is_household_member(household_id))
    with check (public.is_household_member(household_id));

create table if not exists public.bill_occurrences (
    id uuid primary key default gen_random_uuid(),
    bill_id uuid not null references public.recurring_bills(id) on delete cascade,
    household_id uuid not null references public.households(id) on delete cascade,
    occurrence_key text not null,
    due_date date not null,
    amount_paise bigint not null check (amount_paise > 0),
    status_by_member_json jsonb not null default '{}'::jsonb,
    linked_expense_id uuid,
    created_at timestamptz not null default now(),
    unique (bill_id, occurrence_key)
);
alter table public.bill_occurrences enable row level security;
create policy bill_occurrences_household_all on public.bill_occurrences
    for all using (public.is_household_member(household_id))
    with check (public.is_household_member(household_id));

-- 5. Household meal polls (attendance & kitchen headcount only; never generates charges)
create table if not exists public.meal_polls (
    id uuid primary key default gen_random_uuid(),
    household_id uuid not null references public.households(id) on delete cascade,
    poll_date date not null,
    slot text not null check (slot in ('BREAKFAST', 'LUNCH', 'DINNER')),
    user_id uuid not null references auth.users(id),
    attending boolean not null default true,
    note text,
    updated_at timestamptz not null default now(),
    unique (household_id, poll_date, slot, user_id)
);
alter table public.meal_polls enable row level security;
create policy meal_polls_household_all on public.meal_polls
    for all using (public.is_household_member(household_id))
    with check (public.is_household_member(household_id));

-- 6. Trip shared pool contributions & spends
create table if not exists public.trip_pool_txns (
    id uuid primary key default gen_random_uuid(),
    group_id uuid not null,
    household_id uuid not null references public.households(id) on delete cascade,
    type text not null check (type in ('CONTRIBUTION', 'POOL_SPEND')),
    member_id uuid not null references auth.users(id),
    description text not null,
    amount_paise bigint not null check (amount_paise > 0),
    txn_date date not null,
    currency_code text not null default 'INR',
    original_amount_minor bigint,
    fx_rate_micros bigint,
    created_at timestamptz not null default now()
);
alter table public.trip_pool_txns enable row level security;
create policy trip_pool_txns_household_all on public.trip_pool_txns
    for all using (public.is_household_member(household_id))
    with check (public.is_household_member(household_id));

-- 7. Personal finance & budgets (strictly owner-only RLS — roommates can NEVER read)
create table if not exists public.personal_txns (
    id uuid primary key default gen_random_uuid(),
    owner_user_id uuid not null references auth.users(id) on delete cascade,
    account_name text not null,
    account_type text not null,
    direction text not null check (direction in ('DEBIT', 'CREDIT', 'TRANSFER')),
    category text not null,
    description text not null,
    amount_paise bigint not null check (amount_paise > 0),
    txn_date date not null,
    notes text,
    created_at timestamptz not null default now()
);
alter table public.personal_txns enable row level security;
create policy personal_txns_owner_only on public.personal_txns
    for all using (owner_user_id = auth.uid())
    with check (owner_user_id = auth.uid());

create table if not exists public.personal_budgets (
    id uuid primary key default gen_random_uuid(),
    owner_user_id uuid not null references auth.users(id) on delete cascade,
    month_key text not null,
    category text not null,
    limit_paise bigint not null check (limit_paise >= 0),
    created_at timestamptz not null default now(),
    unique (owner_user_id, month_key, category)
);
alter table public.personal_budgets enable row level security;
create policy personal_budgets_owner_only on public.personal_budgets
    for all using (owner_user_id = auth.uid())
    with check (owner_user_id = auth.uid());
