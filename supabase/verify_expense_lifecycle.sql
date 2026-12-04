-- Auto Split — Read-Only SQL Verification Script (PostgreSQL / Supabase)
-- Checks schema columns, RLS policies, atomic RPC signatures/grants, and expense-to-share invariants.

-- 1. Verify soft-delete columns and active-date partial index exist
select column_name, data_type, is_nullable
from information_schema.columns
where table_schema = 'public'
  and table_name = 'expenses'
  and column_name in ('id', 'household_id', 'client_operation_id', 'amount_paise', 'recorded_by_user_id', 'purchase_date', 'version', 'sync_seq', 'deleted_at', 'deleted_by_user_id')
order by ordinal_position;

select indexname, indexdef
from pg_indexes
where schemaname = 'public'
  and tablename = 'expenses'
order by indexname;

-- 2. Verify active-row RLS policy on expenses
select schemaname, tablename, policyname, cmd, qual
from pg_policies
where schemaname = 'public'
  and tablename in ('expenses', 'expense_shares', 'expense_edit_history', 'expense_operations', 'settlements')
order by tablename, policyname;

-- 3. Verify atomic RPC signatures and security definer settings
select
    p.proname as function_name,
    pg_get_function_identity_arguments(p.oid) as args,
    p.prosecdef as security_definer,
    has_function_privilege('authenticated', p.oid, 'EXECUTE') as authenticated_can_execute,
    has_function_privilege('anon', p.oid, 'EXECUTE') as anon_can_execute
from pg_proc p
join pg_namespace n on n.oid = p.pronamespace
where n.nspname = 'public'
  and p.proname in (
      'create_expense_atomic',
      'edit_expense_atomic',
      'delete_expense_atomic',
      'pull_household_expenses_since',
      'is_household_member'
  )
order by p.proname;

-- 4. Verify ledger invariant: active expenses match the exact sum of their shares; soft-deleted expenses have zero dangling shares
select
    e.id,
    e.household_id,
    e.amount_paise,
    coalesce(sum(s.share_paise), 0) as sum_shares_paise,
    e.deleted_at
from public.expenses e
left join public.expense_shares s on s.expense_id = e.id
group by e.id, e.household_id, e.amount_paise, e.deleted_at
having (e.deleted_at is null and coalesce(sum(s.share_paise), 0) <> e.amount_paise)
    or (e.deleted_at is not null and count(s.expense_id) > 0);
