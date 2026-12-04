-- Auto Split: Shared Household Ledger Schema, RLS, and Atomic RPCs
-- Target: Supabase PostgreSQL 15+
-- No demo data or seed accounts are included in this migration.

create extension if not exists pgcrypto;

create table if not exists public.households (
    id uuid primary key default gen_random_uuid(),
    name text not null check (char_length(trim(name)) > 0),
    currency text not null default 'INR',
    timezone text not null default 'Asia/Kolkata',
    member_capacity int not null default 3 check (member_capacity > 0),
    monthly_rent_per_person_paise bigint not null default 550000 check (monthly_rent_per_person_paise >= 0),
    monthly_rent_total_paise bigint not null default 1650000 check (monthly_rent_total_paise >= 0),
    created_at timestamptz not null default now()
);

create table if not exists public.profiles (
    user_id uuid primary key references auth.users(id) on delete cascade,
    display_name text not null check (char_length(trim(display_name)) > 0),
    email text not null,
    created_at timestamptz not null default now()
);

create table if not exists public.memberships (
    id uuid primary key default gen_random_uuid(),
    household_id uuid not null references public.households(id) on delete cascade,
    user_id uuid not null references auth.users(id) on delete cascade,
    sort_order int not null check (sort_order >= 0),
    joined_at timestamptz not null default now(),
    unique (household_id, user_id)
);

-- Invite-only household provisioning (disable open public registration in Supabase Auth settings)
create table if not exists public.household_invites (
    code text primary key,
    household_id uuid not null references public.households(id) on delete cascade,
    invited_email text not null,
    sort_order int not null check (sort_order >= 0),
    claimed_by uuid references auth.users(id),
    claimed_at timestamptz,
    expires_at timestamptz not null
);

create table if not exists public.payment_details (
    user_id uuid primary key references auth.users(id) on delete cascade,
    household_id uuid not null references public.households(id) on delete cascade,
    upi_id text,
    qr_storage_path text,
    updated_at timestamptz not null default now()
);

create table if not exists public.expenses (
    id uuid primary key default gen_random_uuid(),
    household_id uuid not null references public.households(id) on delete cascade,
    client_operation_id uuid not null unique,
    description text not null check (char_length(trim(description)) > 0),
    amount_paise bigint not null check (amount_paise > 0),
    payer_user_id uuid not null references auth.users(id),
    recorded_by_user_id uuid not null references auth.users(id),
    purchase_date date not null,
    version int not null default 1 check (version >= 1),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create table if not exists public.expense_shares (
    expense_id uuid not null references public.expenses(id) on delete cascade,
    household_id uuid not null references public.households(id) on delete cascade,
    user_id uuid not null references auth.users(id),
    share_paise bigint not null check (share_paise > 0),
    primary key (expense_id, user_id)
);

create table if not exists public.expense_edit_history (
    id uuid primary key default gen_random_uuid(),
    expense_id uuid not null references public.expenses(id) on delete cascade,
    household_id uuid not null references public.households(id) on delete cascade,
    edited_by_user_id uuid not null references auth.users(id),
    previous_version int not null,
    previous_description text not null,
    previous_amount_paise bigint not null,
    previous_payer_user_id uuid not null,
    previous_purchase_date date not null,
    previous_shares_json jsonb not null,
    edited_at timestamptz not null default now()
);

create table if not exists public.settlements (
    id uuid primary key default gen_random_uuid(),
    household_id uuid not null references public.households(id) on delete cascade,
    client_operation_id uuid not null unique,
    from_user_id uuid not null references auth.users(id),
    to_user_id uuid not null references auth.users(id),
    amount_paise bigint not null check (amount_paise > 0),
    status text not null check (status in ('AWAITING_CONFIRMATION', 'CONFIRMED', 'NOT_RECEIVED', 'FAILED')),
    payment_provider text not null default 'UPI_MANUAL' check (payment_provider in ('UPI_MANUAL', 'CASHFREE')),
    external_reference text,
    created_at timestamptz not null default now(),
    confirmed_at timestamptz,
    confirmed_by_user_id uuid references auth.users(id),
    check (from_user_id <> to_user_id)
);

create table if not exists public.monthly_rent_status (
    household_id uuid not null references public.households(id) on delete cascade,
    user_id uuid not null references auth.users(id) on delete cascade,
    year_month text not null check (year_month ~ '^\d{4}-\d{2}$'),
    status text not null check (status in ('UNPAID', 'PAID')),
    amount_paise bigint not null check (amount_paise >= 0),
    paid_at timestamptz,
    popup_dismissed boolean not null default false,
    updated_at timestamptz not null default now(),
    primary key (household_id, user_id, year_month)
);

create index if not exists idx_memberships_user on public.memberships(user_id);
create index if not exists idx_expenses_household_date on public.expenses(household_id, purchase_date desc);
create index if not exists idx_settlements_household on public.settlements(household_id, created_at desc);

-- Helper: verifies caller belongs to the target household
create or replace function public.is_household_member(target_household_id uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
    select exists (
        select 1
        from public.memberships m
        where m.household_id = target_household_id
          and m.user_id = auth.uid()
    );
$$;

-- Enable Row-Level Security on every table
alter table public.households enable row level security;
alter table public.profiles enable row level security;
alter table public.memberships enable row level security;
alter table public.household_invites enable row level security;
alter table public.payment_details enable row level security;
alter table public.expenses enable row level security;
alter table public.expense_shares enable row level security;
alter table public.expense_edit_history enable row level security;
alter table public.settlements enable row level security;
alter table public.monthly_rent_status enable row level security;

-- Read policies strictly scoped to household boundary
create policy households_select_member on public.households
    for select using (public.is_household_member(id));

create policy profiles_select_household on public.profiles
    for select using (
        user_id = auth.uid() or exists (
            select 1 from public.memberships m1
            join public.memberships m2 on m1.household_id = m2.household_id
            where m1.user_id = auth.uid() and m2.user_id = profiles.user_id
        )
    );

create policy profiles_upsert_self on public.profiles
    for all using (user_id = auth.uid()) with check (user_id = auth.uid());

create policy memberships_select_household on public.memberships
    for select using (public.is_household_member(household_id));

-- Only the owner of payment_details can update their own UPI ID / QR
create policy payment_details_select_household on public.payment_details
    for select using (public.is_household_member(household_id));

create policy payment_details_upsert_self on public.payment_details
    for all using (user_id = auth.uid() and public.is_household_member(household_id))
    with check (user_id = auth.uid() and public.is_household_member(household_id));

create policy expenses_select_household on public.expenses
    for select using (public.is_household_member(household_id));

create policy expense_shares_select_household on public.expense_shares
    for select using (public.is_household_member(household_id));

create policy expense_history_select_household on public.expense_edit_history
    for select using (public.is_household_member(household_id));

create policy settlements_select_household on public.settlements
    for select using (public.is_household_member(household_id));

create policy rent_status_select_household on public.monthly_rent_status
    for select using (public.is_household_member(household_id));

create policy rent_status_upsert_self on public.monthly_rent_status
    for all using (user_id = auth.uid() and public.is_household_member(household_id))
    with check (user_id = auth.uid() and public.is_household_member(household_id));

-- Atomic RPC: claim invite code (invite-only provisioning)
create or replace function public.claim_household_invite(p_code text)
returns uuid
language plpgsql
security definer
set search_path = public
as $$
declare
    v_invite record;
    v_count int;
    v_cap int;
begin
    if auth.uid() is null then
        raise exception 'Authentication required';
    end if;

    select * into v_invite
    from public.household_invites
    where code = p_code
      and claimed_by is null
      and expires_at > now()
    for update;

    if not found then
        raise exception 'Invite code is invalid or already claimed';
    end if;

    select member_capacity into v_cap from public.households where id = v_invite.household_id;
    select count(*) into v_count from public.memberships where household_id = v_invite.household_id;

    if v_count >= v_cap then
        raise exception 'Household already has all % members', v_cap;
    end if;

    insert into public.memberships (household_id, user_id, sort_order)
    values (v_invite.household_id, auth.uid(), v_invite.sort_order)
    on conflict (household_id, user_id) do nothing;

    update public.household_invites
    set claimed_by = auth.uid(), claimed_at = now()
    where code = p_code;

    return v_invite.household_id;
end;
$$;

-- Atomic RPC: create expense + shares with server-side sum validation and operation idempotency
create or replace function public.create_expense_atomic(
    p_expense_id uuid,
    p_household_id uuid,
    p_client_operation_id uuid,
    p_description text,
    p_amount_paise bigint,
    p_payer_user_id uuid,
    p_purchase_date date,
    p_shares jsonb -- [{"user_id":"...","share_paise":1000}, ...]
)
returns uuid
language plpgsql
security definer
set search_path = public
as $$
declare
    v_existing_id uuid;
    v_sum bigint;
    v_item jsonb;
    v_part_user uuid;
    v_part_share bigint;
begin
    if not public.is_household_member(p_household_id) then
        raise exception 'Forbidden: caller is not a member of this household';
    end if;

    select id into v_existing_id
    from public.expenses
    where client_operation_id = p_client_operation_id;

    if v_existing_id is not null then
        return v_existing_id;
    end if;

    if p_amount_paise <= 0 or char_length(trim(p_description)) = 0 then
        raise exception 'Invalid expense description or amount';
    end if;

    if not exists (select 1 from public.memberships where household_id = p_household_id and user_id = p_payer_user_id) then
        raise exception 'Payer must belong to the household';
    end if;

    select coalesce(sum((elem->>'share_paise')::bigint), 0)
    into v_sum
    from jsonb_array_elements(p_shares) as elem;

    if v_sum <> p_amount_paise then
        raise exception 'Share total (%) does not equal expense amount (%)', v_sum, p_amount_paise;
    end if;

    insert into public.expenses (
        id, household_id, client_operation_id, description, amount_paise,
        payer_user_id, recorded_by_user_id, purchase_date, version
    ) values (
        p_expense_id, p_household_id, p_client_operation_id, trim(p_description), p_amount_paise,
        p_payer_user_id, auth.uid(), p_purchase_date, 1
    );

    for v_item in select * from jsonb_array_elements(p_shares) loop
        v_part_user := (v_item->>'user_id')::uuid;
        v_part_share := (v_item->>'share_paise')::bigint;
        if v_part_share <= 0 then
            raise exception 'Each participant share must be positive';
        end if;
        if not exists (select 1 from public.memberships where household_id = p_household_id and user_id = v_part_user) then
            raise exception 'Participant must belong to the household';
        end if;
        insert into public.expense_shares (expense_id, household_id, user_id, share_paise)
        values (p_expense_id, p_household_id, v_part_user, v_part_share);
    end loop;

    return p_expense_id;
end;
$$;

-- Atomic RPC: edit expense with authorization (original recorder), edit history, and optimistic locking
create or replace function public.edit_expense_atomic(
    p_expense_id uuid,
    p_expected_version int,
    p_description text,
    p_amount_paise bigint,
    p_payer_user_id uuid,
    p_purchase_date date,
    p_shares jsonb
)
returns int
language plpgsql
security definer
set search_path = public
as $$
declare
    v_exp record;
    v_prev_shares jsonb;
    v_sum bigint;
    v_item jsonb;
    v_new_version int;
begin
    select * into v_exp
    from public.expenses
    where id = p_expense_id
    for update;

    if not found then
        raise exception 'Expense not found';
    end if;

    if not public.is_household_member(v_exp.household_id) then
        raise exception 'Forbidden: cross-household access denied';
    end if;

    if v_exp.recorded_by_user_id <> auth.uid() then
        raise exception 'Forbidden: only the original recorder can edit this purchase';
    end if;

    if v_exp.version <> p_expected_version then
        raise exception 'CONFLICT: Expense was modified by another device (server version %, expected %)', v_exp.version, p_expected_version;
    end if;

    select coalesce(sum((elem->>'share_paise')::bigint), 0)
    into v_sum
    from jsonb_array_elements(p_shares) as elem;

    if v_sum <> p_amount_paise then
        raise exception 'Share total (%) does not equal expense amount (%)', v_sum, p_amount_paise;
    end if;

    select jsonb_agg(jsonb_build_object('user_id', user_id, 'share_paise', share_paise))
    into v_prev_shares
    from public.expense_shares
    where expense_id = p_expense_id;

    insert into public.expense_edit_history (
        expense_id, household_id, edited_by_user_id, previous_version,
        previous_description, previous_amount_paise, previous_payer_user_id,
        previous_purchase_date, previous_shares_json
    ) values (
        v_exp.id, v_exp.household_id, auth.uid(), v_exp.version,
        v_exp.description, v_exp.amount_paise, v_exp.payer_user_id,
        v_exp.purchase_date, coalesce(v_prev_shares, '[]'::jsonb)
    );

    v_new_version := v_exp.version + 1;

    update public.expenses
    set description = trim(p_description),
        amount_paise = p_amount_paise,
        payer_user_id = p_payer_user_id,
        purchase_date = p_purchase_date,
        version = v_new_version,
        updated_at = now()
    where id = p_expense_id;

    delete from public.expense_shares where expense_id = p_expense_id;

    for v_item in select * from jsonb_array_elements(p_shares) loop
        insert into public.expense_shares (expense_id, household_id, user_id, share_paise)
        values (p_expense_id, v_exp.household_id, (v_item->>'user_id')::uuid, (v_item->>'share_paise')::bigint);
    end loop;

    return v_new_version;
end;
$$;

-- Atomic RPC: sender reports "I've paid" -> AWAITING_CONFIRMATION
create or replace function public.report_settlement_atomic(
    p_settlement_id uuid,
    p_household_id uuid,
    p_client_operation_id uuid,
    p_to_user_id uuid,
    p_amount_paise bigint,
    p_external_reference text default null
)
returns uuid
language plpgsql
security definer
set search_path = public
as $$
declare
    v_existing_id uuid;
begin
    if not public.is_household_member(p_household_id) then
        raise exception 'Forbidden: cross-household access denied';
    end if;

    select id into v_existing_id
    from public.settlements
    where client_operation_id = p_client_operation_id;

    if v_existing_id is not null then
        return v_existing_id;
    end if;

    if auth.uid() = p_to_user_id then
        raise exception 'Recipient cannot be the same as sender';
    end if;

    if not exists (select 1 from public.memberships where household_id = p_household_id and user_id = p_to_user_id) then
        raise exception 'Recipient must belong to the household';
    end if;

    insert into public.settlements (
        id, household_id, client_operation_id, from_user_id, to_user_id,
        amount_paise, status, payment_provider, external_reference
    ) values (
        p_settlement_id, p_household_id, p_client_operation_id, auth.uid(), p_to_user_id,
        p_amount_paise, 'AWAITING_CONFIRMATION', 'UPI_MANUAL', p_external_reference
    );

    return p_settlement_id;
end;
$$;

-- Atomic RPC: ONLY recipient can confirm receipt or report not received; repeated calls are idempotent
create or replace function public.confirm_settlement_atomic(
    p_settlement_id uuid,
    p_received boolean
)
returns text
language plpgsql
security definer
set search_path = public
as $$
declare
    v_settlement record;
    v_target_status text;
begin
    select * into v_settlement
    from public.settlements
    where id = p_settlement_id
    for update;

    if not found then
        raise exception 'Settlement not found';
    end if;

    if not public.is_household_member(v_settlement.household_id) then
        raise exception 'Forbidden: cross-household access denied';
    end if;

    if v_settlement.to_user_id <> auth.uid() then
        raise exception 'Forbidden: only the recipient can confirm or reject receipt';
    end if;

    -- Idempotent: if already finalized, return current status without double-applying
    if v_settlement.status in ('CONFIRMED', 'NOT_RECEIVED') then
        return v_settlement.status;
    end if;

    v_target_status := case when p_received then 'CONFIRMED' else 'NOT_RECEIVED' end;

    update public.settlements
    set status = v_target_status,
        confirmed_at = now(),
        confirmed_by_user_id = auth.uid()
    where id = p_settlement_id;

    return v_target_status;
end;
$$;
