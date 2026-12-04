-- Auto Split — Phase 3 Migration: Operation-ID Conflict Protection, Monotonic Sync Cursor & Realtime
-- Preserves all existing Phase 1 / Phase 2 tables and rows.

-- 1. Add monotonic server-issued sync cursor on expenses
alter table public.expenses
    add column if not exists sync_seq bigserial;

create index if not exists idx_expenses_household_sync_seq
    on public.expenses(household_id, sync_seq asc);

-- 2. Track canonical operation payload digests to distinguish safe retries from ID reuse conflicts
create table if not exists public.expense_operations (
    client_operation_id uuid primary key,
    household_id uuid not null references public.households(id) on delete cascade,
    expense_id uuid not null references public.expenses(id) on delete cascade,
    recorded_by_user_id uuid not null references auth.users(id),
    payload_digest text not null,
    created_at timestamptz not null default now()
);

alter table public.expense_operations enable row level security;

do $$
begin
    if not exists (
        select 1 from pg_policies
        where schemaname = 'public' and tablename = 'expense_operations' and policyname = 'expense_ops_select_household'
    ) then
        create policy expense_ops_select_household on public.expense_operations
            for select using (public.is_household_member(household_id));
    end if;
end $$;

-- Backfill digests for any existing expenses created before 003
insert into public.expense_operations (client_operation_id, household_id, expense_id, recorded_by_user_id, payload_digest)
select
    e.client_operation_id,
    e.household_id,
    e.id,
    e.recorded_by_user_id,
    encode(
        digest(
            e.household_id::text || '|' || trim(e.description) || '|' || e.amount_paise::text || '|' ||
            e.payer_user_id::text || '|' || e.purchase_date::text || '|' ||
            coalesce((
                select string_agg(s.user_id::text || ':' || s.share_paise::text, ',' order by s.user_id::text)
                from public.expense_shares s
                where s.expense_id = e.id
            ), ''),
            'sha256'
        ),
        'hex'
    )
from public.expenses e
on conflict (client_operation_id) do nothing;

-- 3. Upgrade create_expense_atomic with payload digest conflict checks and full JSONB record return
drop function if exists public.create_expense_atomic(uuid, uuid, uuid, text, bigint, uuid, date, jsonb);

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
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_existing_op record;
    v_canonical_shares text;
    v_digest text;
    v_sum bigint;
    v_item jsonb;
    v_part_user uuid;
    v_part_share bigint;
    v_target_expense_id uuid;
    v_result jsonb;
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

    if not exists (select 1 from public.memberships where household_id = p_household_id and user_id = p_payer_user_id) then
        raise exception 'Payer must belong to the household';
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

    v_digest := encode(
        digest(
            p_household_id::text || '|' || trim(p_description) || '|' || p_amount_paise::text || '|' ||
            p_payer_user_id::text || '|' || p_purchase_date::text || '|' || v_canonical_shares,
            'sha256'
        ),
        'hex'
    );

    -- Lock operation row if already committed (safe under concurrent retries)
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
            payer_user_id, recorded_by_user_id, purchase_date, version
        ) values (
            v_target_expense_id, p_household_id, p_client_operation_id, trim(p_description), p_amount_paise,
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

-- 4. Bump sync_seq when an expense is edited so cursor sync downloads edits too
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
        sync_seq = nextval(pg_get_serial_sequence('public.expenses', 'sync_seq')),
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

-- 5. Cursor-paginated change feed RPC ordered strictly by sync_seq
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
                    'version', t.version,
                    'sync_seq', t.sync_seq,
                    'created_at', t.created_at,
                    'expense_shares', coalesce((
                        select jsonb_agg(jsonb_build_object('user_id', s.user_id, 'share_paise', s.share_paise))
                        from public.expense_shares s where s.expense_id = t.id
                    ), '[]'::jsonb),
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

-- 6. Enable Supabase Realtime on household tables
do $$
begin
    alter publication supabase_realtime add table public.expenses;
exception when duplicate_object then null;
end $$;
do $$
begin
    alter publication supabase_realtime add table public.expense_shares;
exception when duplicate_object then null;
end $$;
do $$
begin
    alter publication supabase_realtime add table public.settlements;
exception when duplicate_object then null;
end $$;
do $$
begin
    alter publication supabase_realtime add table public.monthly_rent_status;
exception when duplicate_object then null;
end $$;
