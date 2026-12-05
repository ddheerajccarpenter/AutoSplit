-- Auto Split — Migration 005: Flexible Splits, Multi-Payer, Itemised Metadata, Cash Settlements, and Room Split Rules
-- Target: Supabase PostgreSQL 15+ (Run after 001..004)

-- 1. Extend public.expenses with split_mode, multi-payer contributions, split_details, category, merchant, notes
alter table public.expenses
    add column if not exists split_mode text not null default 'EQUAL'
        check (split_mode in ('EQUAL', 'EXACT', 'PERCENTAGE', 'SHARES', 'ITEMISED')),
    add column if not exists payer_contributions_json jsonb not null default '[]'::jsonb,
    add column if not exists split_details_json jsonb,
    add column if not exists category text not null default 'General',
    add column if not exists merchant text,
    add column if not exists notes text;

-- 2. Allow CASH alongside UPI_MANUAL and CASHFREE on settlements
alter table public.settlements
    drop constraint if exists settlements_payment_provider_check;

alter table public.settlements
    add constraint settlements_payment_provider_check
    check (payment_provider in ('UPI_MANUAL', 'CASHFREE', 'CASH'));

-- 3. Reusable room/group allocation rules
create table if not exists public.split_rules (
    id uuid primary key default gen_random_uuid(),
    household_id uuid not null references public.households(id) on delete cascade,
    name text not null check (char_length(trim(name)) > 0),
    split_mode text not null check (split_mode in ('EQUAL', 'EXACT', 'PERCENTAGE', 'SHARES', 'ITEMISED')),
    config_json jsonb not null default '{}'::jsonb,
    created_by_user_id uuid not null references auth.users(id),
    created_at timestamptz not null default now()
);

create index if not exists idx_split_rules_household on public.split_rules(household_id);

alter table public.split_rules enable row level security;

do $$
begin
    if not exists (
        select 1 from pg_policies
        where schemaname = 'public' and tablename = 'split_rules' and policyname = 'split_rules_household_all'
    ) then
        create policy split_rules_household_all on public.split_rules
            for all
            using (public.is_household_member(household_id))
            with check (public.is_household_member(household_id));
    end if;
end $$;

-- 4. Upgrade create_expense_atomic with optional multi-payer, split_mode, split_details, category, merchant, notes
drop function if exists public.create_expense_atomic(uuid, uuid, uuid, text, bigint, uuid, date, jsonb);

create or replace function public.create_expense_atomic(
    p_expense_id uuid,
    p_household_id uuid,
    p_client_operation_id uuid,
    p_description text,
    p_amount_paise bigint,
    p_payer_user_id uuid,
    p_purchase_date date,
    p_shares jsonb,
    p_split_mode text default 'EQUAL',
    p_payer_contributions jsonb default '[]'::jsonb,
    p_split_details jsonb default null,
    p_category text default 'General',
    p_merchant text default null,
    p_notes text default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_existing_op record;
    v_canonical_shares text;
    v_canonical_payers text;
    v_digest text;
    v_sum bigint;
    v_payer_sum bigint;
    v_item jsonb;
    v_part_user uuid;
    v_part_share bigint;
    v_target_expense_id uuid;
    v_result jsonb;
    v_split_mode text;
    v_payers jsonb;
begin
    if auth.uid() is null then
        raise exception 'Authentication required';
    end if;

    if not public.is_household_member(p_household_id) then
        raise exception 'Forbidden: caller is not a member of this household';
    end if;

    if p_amount_paise <= 0 or char_length(trim(p_description)) = 0 then
        raise exception 'Invalid expense description or amount';
    end if;

    v_split_mode := coalesce(nullif(trim(p_split_mode), ''), 'EQUAL');
    if v_split_mode not in ('EQUAL', 'EXACT', 'PERCENTAGE', 'SHARES', 'ITEMISED') then
        raise exception 'Invalid split mode: %', v_split_mode;
    end if;

    if not exists (select 1 from public.memberships where household_id = p_household_id and user_id = p_payer_user_id) then
        raise exception 'Payer must belong to the household';
    end if;

    v_payers := coalesce(p_payer_contributions, '[]'::jsonb);
    if jsonb_typeof(v_payers) = 'array' and jsonb_array_length(v_payers) > 0 then
        select coalesce(sum((elem->>'paid_paise')::bigint), 0)
        into v_payer_sum
        from jsonb_array_elements(v_payers) as elem;
        if v_payer_sum <> p_amount_paise then
            raise exception 'Payer contributions total (%) does not equal expense amount (%)', v_payer_sum, p_amount_paise;
        end if;
        for v_item in select * from jsonb_array_elements(v_payers) loop
            if (v_item->>'paid_paise')::bigint <= 0 then
                raise exception 'Each payer contribution must be positive';
            end if;
            if not exists (select 1 from public.memberships where household_id = p_household_id and user_id = (v_item->>'user_id')::uuid) then
                raise exception 'Each payer must belong to the household';
            end if;
        end loop;
    else
        v_payers := jsonb_build_array(jsonb_build_object('user_id', p_payer_user_id, 'paid_paise', p_amount_paise));
    end if;

    select coalesce(sum((elem->>'share_paise')::bigint), 0)
    into v_sum
    from jsonb_array_elements(p_shares) as elem;

    if v_sum <> p_amount_paise then
        raise exception 'Share total (%) does not equal expense amount (%)', v_sum, p_amount_paise;
    end if;

    select coalesce(
        string_agg(((elem->>'user_id')::uuid)::text || ':' || ((elem->>'share_paise')::bigint)::text, ',' order by ((elem->>'user_id')::uuid)::text),
        ''
    )
    into v_canonical_shares
    from jsonb_array_elements(p_shares) as elem;

    select coalesce(
        string_agg(((elem->>'user_id')::uuid)::text || ':' || ((elem->>'paid_paise')::bigint)::text, ',' order by ((elem->>'user_id')::uuid)::text),
        ''
    )
    into v_canonical_payers
    from jsonb_array_elements(v_payers) as elem;

    v_digest := encode(
        digest(
            p_household_id::text || '|' || trim(p_description) || '|' || p_amount_paise::text || '|' ||
            p_payer_user_id::text || '|' || p_purchase_date::text || '|' || v_split_mode || '|' ||
            v_canonical_shares || '|' || v_canonical_payers,
            'sha256'
        ),
        'hex'
    );

    select * into v_existing_op
    from public.expense_operations
    where client_operation_id = p_client_operation_id
    for update;

    if found then
        if v_existing_op.payload_digest <> v_digest then
            raise exception 'CONFLICT: Operation ID % already committed with different purchase details', p_client_operation_id;
        end if;
        v_target_expense_id := v_existing_op.expense_id;
    else
        v_target_expense_id := p_expense_id;

        insert into public.expenses (
            id, household_id, client_operation_id, description, amount_paise,
            payer_user_id, recorded_by_user_id, purchase_date, version,
            split_mode, payer_contributions_json, split_details_json, category, merchant, notes
        ) values (
            v_target_expense_id, p_household_id, p_client_operation_id, trim(p_description), p_amount_paise,
            p_payer_user_id, auth.uid(), p_purchase_date, 1,
            v_split_mode, v_payers, p_split_details, coalesce(nullif(trim(p_category), ''), 'General'),
            nullif(trim(p_merchant), ''), nullif(trim(p_notes), '')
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
            values (v_target_expense_id, p_household_id, v_part_user, v_part_share);
        end loop;

        insert into public.expense_operations (
            client_operation_id, household_id, expense_id, recorded_by_user_id, payload_digest
        ) values (
            p_client_operation_id, p_household_id, v_target_expense_id, auth.uid(), v_digest
        );
    end if;

    select jsonb_build_object(
        'id', e.id,
        'household_id', e.household_id,
        'client_operation_id', e.client_operation_id,
        'description', e.description,
        'amount_paise', e.amount_paise,
        'payer_user_id', e.payer_user_id,
        'recorded_by_user_id', e.recorded_by_user_id,
        'purchase_date', e.purchase_date,
        'split_mode', e.split_mode,
        'payer_contributions_json', e.payer_contributions_json,
        'split_details_json', e.split_details_json,
        'category', e.category,
        'merchant', e.merchant,
        'notes', e.notes,
        'version', e.version,
        'sync_seq', e.sync_seq,
        'created_at', e.created_at,
        'shares', coalesce((
            select jsonb_agg(jsonb_build_object('user_id', s.user_id, 'share_paise', s.share_paise))
            from public.expense_shares s where s.expense_id = e.id
        ), '[]'::jsonb)
    )
    into v_result
    from public.expenses e
    where e.id = v_target_expense_id;

    return v_result;
end;
$$;

-- 5. Upgrade edit_expense_atomic with optional split_mode, multi-payer, split_details, category, merchant, notes
drop function if exists public.edit_expense_atomic(uuid, int, text, bigint, uuid, date, jsonb);

create or replace function public.edit_expense_atomic(
    p_expense_id uuid,
    p_expected_version int,
    p_description text,
    p_amount_paise bigint,
    p_payer_user_id uuid,
    p_purchase_date date,
    p_shares jsonb,
    p_split_mode text default 'EQUAL',
    p_payer_contributions jsonb default '[]'::jsonb,
    p_split_details jsonb default null,
    p_category text default 'General',
    p_merchant text default null,
    p_notes text default null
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
    v_payer_sum bigint;
    v_item jsonb;
    v_part_user uuid;
    v_part_share bigint;
    v_new_version int;
    v_split_mode text;
    v_payers jsonb;
begin
    if auth.uid() is null then
        raise exception 'Authentication required';
    end if;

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

    if v_exp.deleted_at is not null then
        raise exception 'Expense has already been deleted';
    end if;

    if v_exp.version <> p_expected_version then
        raise exception 'CONFLICT: Expense was modified by another device (server version %, expected %)', v_exp.version, p_expected_version;
    end if;

    if p_amount_paise <= 0 or char_length(trim(p_description)) = 0 then
        raise exception 'Invalid expense description or amount';
    end if;

    v_split_mode := coalesce(nullif(trim(p_split_mode), ''), 'EQUAL');
    if v_split_mode not in ('EQUAL', 'EXACT', 'PERCENTAGE', 'SHARES', 'ITEMISED') then
        raise exception 'Invalid split mode: %', v_split_mode;
    end if;

    if not exists (
        select 1 from public.memberships
        where household_id = v_exp.household_id and user_id = p_payer_user_id
    ) then
        raise exception 'Payer must belong to the household';
    end if;

    v_payers := coalesce(p_payer_contributions, '[]'::jsonb);
    if jsonb_typeof(v_payers) = 'array' and jsonb_array_length(v_payers) > 0 then
        select coalesce(sum((elem->>'paid_paise')::bigint), 0)
        into v_payer_sum
        from jsonb_array_elements(v_payers) as elem;
        if v_payer_sum <> p_amount_paise then
            raise exception 'Payer contributions total (%) does not equal expense amount (%)', v_payer_sum, p_amount_paise;
        end if;
    else
        v_payers := jsonb_build_array(jsonb_build_object('user_id', p_payer_user_id, 'paid_paise', p_amount_paise));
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
        split_mode = v_split_mode,
        payer_contributions_json = v_payers,
        split_details_json = p_split_details,
        category = coalesce(nullif(trim(p_category), ''), v_exp.category),
        merchant = nullif(trim(p_merchant), ''),
        notes = nullif(trim(p_notes), ''),
        version = v_new_version,
        sync_seq = nextval(pg_get_serial_sequence('public.expenses', 'sync_seq')),
        updated_at = now()
    where id = p_expense_id;

    delete from public.expense_shares where expense_id = p_expense_id;

    for v_item in select * from jsonb_array_elements(p_shares) loop
        v_part_user := (v_item->>'user_id')::uuid;
        v_part_share := (v_item->>'share_paise')::bigint;
        if v_part_share <= 0 then
            raise exception 'Each participant share must be positive';
        end if;
        if not exists (
            select 1 from public.memberships
            where household_id = v_exp.household_id and user_id = v_part_user
        ) then
            raise exception 'Participant must belong to the household';
        end if;
        insert into public.expense_shares (expense_id, household_id, user_id, share_paise)
        values (p_expense_id, v_exp.household_id, v_part_user, v_part_share);
    end loop;

    return v_new_version;
end;
$$;

-- 6. Update report_settlement_atomic to accept p_payment_provider ('UPI_MANUAL' or 'CASH')
drop function if exists public.report_settlement_atomic(uuid, uuid, uuid, uuid, bigint, text);

create or replace function public.report_settlement_atomic(
    p_settlement_id uuid,
    p_household_id uuid,
    p_client_operation_id uuid,
    p_to_user_id uuid,
    p_amount_paise bigint,
    p_external_reference text default null,
    p_payment_provider text default 'UPI_MANUAL'
)
returns uuid
language plpgsql
security definer
set search_path = public
as $$
declare
    v_existing_id uuid;
    v_provider text;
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

    v_provider := case when p_payment_provider in ('UPI_MANUAL', 'CASH') then p_payment_provider else 'UPI_MANUAL' end;

    insert into public.settlements (
        id, household_id, client_operation_id, from_user_id, to_user_id,
        amount_paise, status, payment_provider, external_reference
    ) values (
        p_settlement_id, p_household_id, p_client_operation_id, auth.uid(), p_to_user_id,
        p_amount_paise, 'AWAITING_CONFIRMATION', v_provider, p_external_reference
    );

    return p_settlement_id;
end;
$$;

-- 7. Update pull_household_expenses_since to return new split/payer/category fields
create or replace function public.pull_household_expenses_since(
    p_household_id uuid,
    p_after_seq bigint default 0,
    p_limit int default 50
)
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_limit int;
    v_rows jsonb;
    v_next_cursor bigint;
    v_has_more boolean;
begin
    if auth.uid() is null then
        raise exception 'Authentication required';
    end if;

    if not public.is_household_member(p_household_id) then
        raise exception 'Forbidden: cross-household access denied';
    end if;

    v_limit := greatest(1, least(coalesce(p_limit, 50), 200));

    with page_rows as (
        select e.*
        from public.expenses e
        where e.household_id = p_household_id
          and e.sync_seq > coalesce(p_after_seq, 0)
        order by e.sync_seq asc
        limit v_limit + 1
    ),
    trimmed as (
        select * from page_rows order by sync_seq asc limit v_limit
    )
    select
        coalesce((
            select jsonb_agg(
                jsonb_build_object(
                    'id', t.id,
                    'household_id', t.household_id,
                    'client_operation_id', t.client_operation_id,
                    'description', t.description,
                    'amount_paise', t.amount_paise,
                    'payer_user_id', t.payer_user_id,
                    'recorded_by_user_id', t.recorded_by_user_id,
                    'purchase_date', t.purchase_date,
                    'split_mode', t.split_mode,
                    'payer_contributions_json', t.payer_contributions_json,
                    'split_details_json', t.split_details_json,
                    'category', t.category,
                    'merchant', t.merchant,
                    'notes', t.notes,
                    'version', t.version,
                    'sync_seq', t.sync_seq,
                    'created_at', t.created_at,
                    'deleted_at', t.deleted_at,
                    'expense_shares', case
                        when t.deleted_at is not null then '[]'::jsonb
                        else coalesce((
                            select jsonb_agg(jsonb_build_object('user_id', s.user_id, 'share_paise', s.share_paise))
                            from public.expense_shares s where s.expense_id = t.id
                        ), '[]'::jsonb)
                    end,
                    'expense_edit_history', coalesce((
                        select jsonb_agg(
                            jsonb_build_object(
                                'id', h.id,
                                'edited_by_user_id', h.edited_by_user_id,
                                'previous_version', h.previous_version,
                                'previous_description', h.previous_description,
                                'previous_amount_paise', h.previous_amount_paise,
                                'previous_payer_user_id', h.previous_payer_user_id,
                                'previous_purchase_date', h.previous_purchase_date,
                                'previous_shares_json', h.previous_shares_json,
                                'edited_at', h.edited_at
                            )
                        )
                        from public.expense_edit_history h where h.expense_id = t.id
                    ), '[]'::jsonb)
                )
                order by t.sync_seq asc
            )
            from trimmed t
        ), '[]'::jsonb),
        coalesce((select max(sync_seq) from trimmed), coalesce(p_after_seq, 0)),
        ((select count(*) from page_rows) > v_limit)
    into v_rows, v_next_cursor, v_has_more;

    return jsonb_build_object(
        'items', v_rows,
        'next_cursor', v_next_cursor,
        'has_more', v_has_more
    );
end;
$$;

revoke all on function public.create_expense_atomic(uuid, uuid, uuid, text, bigint, uuid, date, jsonb, text, jsonb, jsonb, text, text, text) from anon, public;
grant execute on function public.create_expense_atomic(uuid, uuid, uuid, text, bigint, uuid, date, jsonb, text, jsonb, jsonb, text, text, text) to authenticated;

revoke all on function public.edit_expense_atomic(uuid, int, text, bigint, uuid, date, jsonb, text, jsonb, jsonb, text, text, text) from anon, public;
grant execute on function public.edit_expense_atomic(uuid, int, text, bigint, uuid, date, jsonb, text, jsonb, jsonb, text, text, text) to authenticated;

revoke all on function public.report_settlement_atomic(uuid, uuid, uuid, uuid, bigint, text, text) from anon, public;
grant execute on function public.report_settlement_atomic(uuid, uuid, uuid, uuid, bigint, text, text) to authenticated;
