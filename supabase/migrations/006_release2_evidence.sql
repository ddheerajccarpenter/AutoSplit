-- Auto Split — Migration 006: Cross-Source Evidence References on Expenses
-- Note: Private imported drafts and personal automation rules remain strictly owner-only in local Room storage
-- until the user explicitly promotes a draft to a shared household expense or links evidence to one.

alter table public.expenses
    add column if not exists evidence_refs_json jsonb not null default '[]'::jsonb;
