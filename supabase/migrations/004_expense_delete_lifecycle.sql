-- Auto Split — Migration 004: Atomic Expense Soft-Delete Lifecycle, Tombstone Sync, and Active-Row RLS
-- Target: Supabase PostgreSQL 15+ (Run after 001_initial_schema.sql, 002_storage_and_invites.sql, 003_phase3_sync_feed.sql)
-- Preserves all existing expenses, shares, edit histories, settlements, rent statuses, and operations.

-- 1. Add soft-delete columns on public.expenses so incremental cursor sync propagates deletions to all roommates
alter table public.expenses
    add column if not exists deleted_at timestamptz,
    add column if not exists deleted_by_user_id uuid references auth.users(id);

create index if not exists idx_expenses_household_active_date
    on public.expenses(household_id, purchase_date desc)
    where deleted_at is null;

-- 2. Scope direct household SELECT policy to active (non-deleted) rows
-- This ensures direct PostgREST queries (web companion & initial date-range reads) never return deleted purchases.
drop policy if exists expenses_select_household on public.expenses;

create policy expenses_select_household on public.expenses
    for select
    using (deleted_at is null and public.is_household_member(household_id));

-- 3. Update edit_expense_atomic so deleted expenses cannot be edited and edit history + shares stay atomic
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
    v_part_user uuid;
    v_part_share bigint;
    v_new_version int;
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

    if not exists (
        select 1 from public.memberships
        where household_id = v_exp.household_id and user_id = p_payer_user_id
    ) then
        raise exception 'Payer must belong to the household';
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

-- 4. Atomic RPC: delete expense with household isolation, original-recorder authorization,
-- optimistic locking, share cleanup, and monotonic sync_seq tombstone for multi-device sync
create or replace function public.delete_expense_atomic(
    p_expense_id uuid,
    p_expected_version int default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_exp record;
    v_new_version int;
    v_new_seq bigint;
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
        raise exception 'Forbidden: only the original recorder can delete this purchase';
    end if;

    -- Idempotent retry guard if this purchase was already deleted by its recorder
    if v_exp.deleted_at is not null then
        return jsonb_build_object(
            'id', v_exp.id,
            'household_id', v_exp.household_id,
            'deleted_at', v_exp.deleted_at,
            'version', v_exp.version,
            'sync_seq', v_exp.sync_seq
        );
    end if;

    if p_expected_version is not null and v_exp.version <> p_expected_version then
        raise exception 'CONFLICT: Expense was modified by another device (server version %, expected %)', v_exp.version, p_expected_version;
    end if;

    v_new_version := v_exp.version + 1;
    v_new_seq := nextval(pg_get_serial_sequence('public.expenses', 'sync_seq'));

    delete from public.expense_shares where expense_id = p_expense_id;

    update public.expenses
    set deleted_at = now(),
        deleted_by_user_id = auth.uid(),
        version = v_new_version,
        sync_seq = v_new_seq,
        updated_at = now()
    where id = p_expense_id;

    return jsonb_build_object(
        'id', v_exp.id,
        'household_id', v_exp.household_id,
        'deleted_at', now(),
        'version', v_new_version,
        'sync_seq', v_new_seq
    );
end;
$$;

-- 5. Update cursor-paginated change feed RPC to emit deleted_at tombstones so synced roommates remove deleted rows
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

-- 6. Explicit execute permissions restricted to authenticated users only
revoke all on function public.create_expense_atomic(uuid, uuid, uuid, text, bigint, uuid, date, jsonb) from anon, public;
grant execute on function public.create_expense_atomic(uuid, uuid, uuid, text, bigint, uuid, date, jsonb) to authenticated;

revoke all on function public.edit_expense_atomic(uuid, int, text, bigint, uuid, date, jsonb) from anon, public;
grant execute on function public.edit_expense_atomic(uuid, int, text, bigint, uuid, date, jsonb) to authenticated;

revoke all on function public.delete_expense_atomic(uuid, int) from anon, public;
grant execute on function public.delete_expense_atomic(uuid, int) to authenticated;

revoke all on function public.pull_household_expenses_since(uuid, bigint, int) from anon, public;
grant execute on function public.pull_household_expenses_since(uuid, bigint, int) to authenticated;
