import { useEffect, useMemo, useRef, useState } from 'react';
import type { Session } from '@supabase/supabase-js';
import {
  GlassButton,
  GlassCard,
  GlassInput,
  GlassNav,
  GlassSegmented,
  GlassSheet
} from '@zakisheriff/liquid-glass';
import { isSupabaseConfigured, supabase } from './lib/supabaseClient';
import {
  allocateProportionalPaise,
  computeBalances,
  computeExpensePairwiseEdges,
  computeItemisedSharesInPaise,
  createSaveAttempt,
  dateRangeForPeriod,
  formatMemberLabel,
  formatPaiseToRupees,
  localTodayIso,
  parseNonNegativeRupeesToPaise,
  parseRupeesToPaise,
  sortActivityNewestFirst,
  splitByPercentagesInPaise,
  splitByWeightsInPaise,
  splitEquallyInPaise,
  type ExpenseLineItem,
  type ExpenseRecord,
  type ExpenseSaveAttempt,
  type Member,
  type SettlementRecord,
  type SpendingPeriod,
  type SplitMode
} from './lib/paise';

type Tab = 'home' | 'activity' | 'balances' | 'add' | 'account' | 'bills';

interface HouseholdInfo {
  id: string;
  name: string;
  timezone: string;
  monthlyRentPerPersonPaise: number;
  monthlyRentTotalPaise: number;
}

export function App() {
  const [session, setSession] = useState<Session | null>(null);
  const [authReady, setAuthReady] = useState(false);

  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [authError, setAuthError] = useState<string | null>(null);
  const [authInfo, setAuthInfo] = useState<string | null>(null);

  const [tab, setTab] = useState<Tab>('home');
  const [period, setPeriod] = useState<SpendingPeriod>('DAY');
  const [periodOffset, setPeriodOffset] = useState(0);

  const [loadingLedger, setLoadingLedger] = useState(false);
  const [hasLoadedOnce, setHasLoadedOnce] = useState(false);
  const [ledgerError, setLedgerError] = useState<string | null>(null);
  const [household, setHousehold] = useState<HouseholdInfo | null>(null);
  const [members, setMembers] = useState<Member[]>([]);
  const [expenses, setExpenses] = useState<ExpenseRecord[]>([]);
  const [settlements, setSettlements] = useState<SettlementRecord[]>([]);
  const [rentStatus, setRentStatus] = useState<'UNPAID' | 'PAID'>('UNPAID');
  const [selectedExpense, setSelectedExpense] = useState<ExpenseRecord | null>(null);

  // Add Expense form state (blank initially, retry-safe operation ID per attempt)
  const [desc, setDesc] = useState('');
  const [amountInput, setAmountInput] = useState('');
  const [payerId, setPayerId] = useState('');
  const [purchaseDate, setPurchaseDate] = useState(() => localTodayIso());
  const [participantIds, setParticipantIds] = useState<string[]>([]);
  const [splitOptionsOpen, setSplitOptionsOpen] = useState(false);
  const [splitMode, setSplitMode] = useState<SplitMode>('EQUAL');
  const [exactInputs, setExactInputs] = useState<Record<string, string>>({});
  const [percentInputs, setPercentInputs] = useState<Record<string, string>>({});
  const [weightInputs, setWeightInputs] = useState<Record<string, string>>({});
  const [lineItems, setLineItems] = useState<Array<{ id: string; name: string; price: string; assigned: string[] }>>([
    { id: 'item-1', name: '', price: '', assigned: [] }
  ]);
  const [taxInput, setTaxInput] = useState('');
  const [deliveryInput, setDeliveryInput] = useState('');
  const [tipInput, setTipInput] = useState('');
  const [discountInput, setDiscountInput] = useState('');
  const [multiPayer, setMultiPayer] = useState(false);
  const [payerAmounts, setPayerAmounts] = useState<Record<string, string>>({});
  const [category, setCategory] = useState('General');
  const [notes, setNotes] = useState('');
  const [simplifyDebts, setSimplifyDebts] = useState(false);
  const [whyMember, setWhyMember] = useState<Member | null>(null);
  const [saveAttempt, setSaveAttempt] = useState<ExpenseSaveAttempt>(() => createSaveAttempt());
  const [saveError, setSaveError] = useState<string | null>(null);
  const [savingExpense, setSavingExpense] = useState(false);
  const touchStartRef = useRef<{ x: number; y: number } | null>(null);
  const primaryTabs: Tab[] = ['home', 'activity', 'balances'];

  // Payment details & password change
  const [myUpiId, setMyUpiId] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [accountMsg, setAccountMsg] = useState<string | null>(null);

  useEffect(() => {
    if (!supabase) {
      setAuthReady(true);
      return;
    }
    supabase.auth.getSession().then(({ data }) => {
      setSession(data.session);
      setAuthReady(true);
    });
    const { data: sub } = supabase.auth.onAuthStateChange((_event, nextSession) => {
      setSession(nextSession);
    });
    return () => sub.subscription.unsubscribe();
  }, []);

  async function loadHouseholdLedger(activeSession: Session) {
    if (!supabase) return;
    setLoadingLedger(true);
    setLedgerError(null);
    try {
      const uid = activeSession.user.id;
      const { data: membership, error: memErr } = await supabase
        .from('memberships')
        .select('household_id')
        .eq('user_id', uid)
        .limit(1)
        .single();
      if (memErr || !membership) throw new Error(memErr?.message ?? 'No household membership found.');

      const hid = membership.household_id as string;
      const [hhRes, memsRes, profRes, payRes, expRes, setRes, rentRes] = await Promise.all([
        supabase.from('households').select('*').eq('id', hid).single(),
        supabase.from('memberships').select('user_id, sort_order').eq('household_id', hid).order('sort_order'),
        supabase.from('profiles').select('user_id, display_name, email'),
        supabase.from('payment_details').select('user_id, upi_id').eq('household_id', hid),
        supabase.from('expenses').select('*, expense_shares(*)').eq('household_id', hid).order('purchase_date', { ascending: false }),
        supabase.from('settlements').select('*').eq('household_id', hid).order('created_at', { ascending: false }),
        supabase.from('monthly_rent_status').select('*').eq('household_id', hid).eq('user_id', uid)
      ]);

      if (hhRes.error) throw hhRes.error;
      if (memsRes.error) throw memsRes.error;
      if (expRes.error) throw expRes.error;
      if (setRes.error) throw setRes.error;

      const profMap = new Map((profRes.data ?? []).map((p: any) => [p.user_id, p]));
      const payMap = new Map((payRes.data ?? []).map((p: any) => [p.user_id, p.upi_id]));

      const loadedMembers: Member[] = (memsRes.data ?? []).map((m: any) => {
        const p = profMap.get(m.user_id) as any;
        return {
          id: m.user_id,
          displayName: p?.display_name ?? 'Member',
          email: p?.email ?? '',
          sortOrder: m.sort_order,
          upiId: (payMap.get(m.user_id) as string | undefined) ?? null
        };
      });

      setHousehold({
        id: hhRes.data.id,
        name: hhRes.data.name,
        timezone: hhRes.data.timezone,
        monthlyRentPerPersonPaise: hhRes.data.monthly_rent_per_person_paise,
        monthlyRentTotalPaise: hhRes.data.monthly_rent_total_paise
      });
      setMembers(loadedMembers);
      setPayerId((prev) => prev || uid);
      setParticipantIds((prev) => (prev.length ? prev : loadedMembers.map((m) => m.id)));
      setMyUpiId((payMap.get(uid) as string | undefined) ?? '');

      setExpenses(
        (expRes.data ?? []).map((e: any) => {
          const contribsRaw = Array.isArray(e.payer_contributions_json) ? e.payer_contributions_json : [];
          const payerContributions: Record<string, number> = {};
          for (const c of contribsRaw) {
            if (c?.user_id && c?.paid_paise > 0) payerContributions[c.user_id] = c.paid_paise;
          }
          return {
            id: e.id,
            clientOperationId: e.client_operation_id,
            householdId: e.household_id,
            description: e.description,
            amountPaise: e.amount_paise,
            payerId: e.payer_user_id,
            recordedById: e.recorded_by_user_id,
            purchaseDateIso: e.purchase_date,
            participantShares: Object.fromEntries(
              (e.expense_shares ?? []).map((s: any) => [s.user_id, s.share_paise])
            ),
            payerContributions,
            splitMode: (e.split_mode as SplitMode) ?? 'EQUAL',
            splitDetails: e.split_details_json ?? null,
            category: e.category ?? 'General',
            merchant: e.merchant ?? null,
            notes: e.notes ?? null,
            version: e.version,
            createdAt: e.created_at
          };
        })
      );

      setSettlements(
        (setRes.data ?? []).map((s: any) => ({
          id: s.id,
          clientOperationId: s.client_operation_id,
          householdId: s.household_id,
          fromUserId: s.from_user_id,
          toUserId: s.to_user_id,
          amountPaise: s.amount_paise,
          status: s.status,
          paymentProvider: s.payment_provider,
          externalReference: s.external_reference,
          createdAt: s.created_at
        }))
      );

      const ym = localTodayIso(hhRes.data.timezone).slice(0, 7);
      const currentRent = (rentRes.data ?? []).find((r: any) => r.year_month === ym);
      setRentStatus(currentRent?.status === 'PAID' ? 'PAID' : 'UNPAID');
      setHasLoadedOnce(true);
    } catch (err: any) {
      // Preserve last known household entries instead of clearing into ₹0 / empty state
      setLedgerError(err?.message ?? 'Failed to load household ledger.');
    } finally {
      setLoadingLedger(false);
    }
  }

  useEffect(() => {
    if (session) {
      loadHouseholdLedger(session);
    }
  }, [session?.user.id]);

  // Real-time expense sync subscription + browser online / focus sync triggers
  useEffect(() => {
    if (!supabase || !session || !household?.id) return;
    const channel = supabase
      .channel(`household-expenses-${household.id}`)
      .on(
        'postgres_changes',
        {
          event: '*',
          schema: 'public',
          table: 'expenses',
          filter: `household_id=eq.${household.id}`
        },
        () => {
          loadHouseholdLedger(session);
        }
      )
      .subscribe();

    const handleOnline = () => loadHouseholdLedger(session);
    const handleVisibility = () => {
      if (document.visibilityState === 'visible') {
        loadHouseholdLedger(session);
      }
    };
    window.addEventListener('online', handleOnline);
    document.addEventListener('visibilitychange', handleVisibility);

    return () => {
      window.removeEventListener('online', handleOnline);
      document.removeEventListener('visibilitychange', handleVisibility);
      supabase?.removeChannel(channel);
    };
  }, [session?.user.id, household?.id]);

  const todayIso = useMemo(
    () => localTodayIso(household?.timezone ?? 'Asia/Kolkata'),
    [household?.timezone]
  );
  const periodRange = useMemo(
    () => dateRangeForPeriod(period, periodOffset, todayIso),
    [period, periodOffset, todayIso]
  );

  const periodExpenses = useMemo(
    () =>
      expenses
        .filter(
          (e) => e.purchaseDateIso >= periodRange.startIso && e.purchaseDateIso < periodRange.endExclusiveIso
        )
        .sort((a, b) => {
          if (a.purchaseDateIso !== b.purchaseDateIso) {
            return b.purchaseDateIso.localeCompare(a.purchaseDateIso);
          }
          const ct = (Date.parse(b.createdAt) || 0) - (Date.parse(a.createdAt) || 0);
          return ct !== 0 ? ct : a.id.localeCompare(b.id);
        }),
    [expenses, periodRange]
  );

  const sortedActivity = useMemo(
    () => sortActivityNewestFirst(expenses, settlements, household?.timezone ?? 'Asia/Kolkata'),
    [expenses, settlements, household?.timezone]
  );

  const roomSpendingPaise = useMemo(
    () => periodExpenses.reduce((sum, e) => sum + e.amountPaise, 0),
    [periodExpenses]
  );

  const mySharePaise = useMemo(
    () =>
      periodExpenses.reduce(
        (sum, e) => sum + (e.participantShares[session?.user.id ?? ''] ?? 0),
        0
      ),
    [periodExpenses, session?.user.id]
  );

  const balances = useMemo(() => {
    if (!session) return { youOwe: [], owedToYou: [], pendingSettlements: [], simplifiedTransfers: [] };
    return computeBalances(members, session.user.id, expenses, settlements);
  }, [members, session, expenses, settlements]);

  if (!authReady) {
    return <div className="app-shell" />;
  }

  if (!isSupabaseConfigured || !supabase) {
    return (
      <div className="app-shell">
        <div className="wordmark">Auto Split</div>
        <h1 className="headline">Web Companion Setup</h1>
        <div className="error-box">
          <strong>Supabase environment is not configured.</strong>
          <p>
            Set <code>VITE_SUPABASE_URL</code> and <code>VITE_SUPABASE_ANON_KEY</code> in <code>web/.env.local</code> to connect this private web companion to your household backend.
          </p>
        </div>
      </div>
    );
  }

  if (!session) {
    return (
      <div className="app-shell">
        <div className="wordmark">Auto Split</div>
        <h1 className="headline">Sign in</h1>
        {authError && <div className="error-box">{authError}</div>}
        {authInfo && <div className="card">{authInfo}</div>}
        <form
          onSubmit={async (e) => {
            e.preventDefault();
            setAuthError(null);
            setAuthInfo(null);
            const { error } = await supabase!.auth.signInWithPassword({ email: email.trim(), password });
            if (error) setAuthError(error.message);
          }}
        >
          <div style={{ display: 'grid', gap: '12px' }}>
            <input
              className="input"
              type="email"
              placeholder="Email"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              required
            />
            <input
              className="input"
              type="password"
              placeholder="Password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              required
            />
            <button className="btn btn-primary" type="submit">
              Sign in
            </button>
            <button
              className="btn btn-outline"
              type="button"
              onClick={async () => {
                setAuthError(null);
                const { error } = await supabase!.auth.resetPasswordForEmail(email.trim());
                if (error) setAuthError(error.message);
                else setAuthInfo('Password reset email sent if the account exists.');
              }}
            >
              Reset password
            </button>
          </div>
        </form>
      </div>
    );
  }

  const itemisedPreview = useMemo(() => {
    if (splitMode !== 'ITEMISED') return null;
    try {
      const items: ExpenseLineItem[] = lineItems.map((li) => {
        const p = parseRupeesToPaise(li.price);
        if (!p || li.assigned.length === 0) throw new Error('incomplete');
        return {
          id: li.id,
          name: li.name.trim() || 'Item',
          quantity: 1,
          lineTotalPaise: p,
          memberWeights: Object.fromEntries(li.assigned.map((id) => [id, 1]))
        };
      });
      return computeItemisedSharesInPaise(items, {
        taxPaise: parseNonNegativeRupeesToPaise(taxInput) ?? 0,
        deliveryPaise: parseNonNegativeRupeesToPaise(deliveryInput) ?? 0,
        tipPaise: parseNonNegativeRupeesToPaise(tipInput) ?? 0,
        discountPaise: parseNonNegativeRupeesToPaise(discountInput) ?? 0
      });
    } catch {
      return null;
    }
  }, [splitMode, lineItems, taxInput, deliveryInput, tipInput, discountInput]);

  const parsedAddPaise =
    splitMode === 'ITEMISED' && itemisedPreview
      ? itemisedPreview.grandTotalPaise
      : parseRupeesToPaise(amountInput);

  const addShares = useMemo(() => {
    if (!parsedAddPaise) return null;
    const active = members.filter((m) => participantIds.includes(m.id)).map((m) => m.id);
    if (splitMode === 'EQUAL') {
      return active.length > 0 ? splitEquallyInPaise(parsedAddPaise, active) : null;
    }
    if (splitMode === 'EXACT') {
      const map: Record<string, number> = {};
      for (const id of active) {
        const p = parseNonNegativeRupeesToPaise(exactInputs[id] ?? '');
        if (p === null) return null;
        if (p > 0) map[id] = p;
      }
      const sum = Object.values(map).reduce((a, b) => a + b, 0);
      return sum === parsedAddPaise && Object.keys(map).length > 0 ? map : null;
    }
    if (splitMode === 'PERCENTAGE') {
      const bps: Record<string, number> = {};
      for (const id of active) {
        const num = Number((percentInputs[id] ?? '0').trim());
        if (!Number.isFinite(num) || num < 0) return null;
        bps[id] = Math.round(num * 100);
      }
      try {
        return splitByPercentagesInPaise(parsedAddPaise, bps);
      } catch {
        return null;
      }
    }
    if (splitMode === 'SHARES') {
      const weights: Record<string, number> = {};
      for (const id of active) {
        const num = Number((weightInputs[id] ?? '1').trim());
        if (!Number.isFinite(num) || num < 0) return null;
        weights[id] = Math.round(num * 100);
      }
      try {
        return splitByWeightsInPaise(parsedAddPaise, weights);
      } catch {
        return null;
      }
    }
    return itemisedPreview?.finalShares ?? null;
  }, [parsedAddPaise, members, participantIds, splitMode, exactInputs, percentInputs, weightInputs, itemisedPreview]);

  const resolvedPayerContribs = useMemo(() => {
    if (!parsedAddPaise) return null;
    if (!multiPayer) return payerId ? { [payerId]: parsedAddPaise } : null;
    const map: Record<string, number> = {};
    for (const m of members) {
      const p = parseNonNegativeRupeesToPaise(payerAmounts[m.id] ?? '');
      if (p === null) return null;
      if (p > 0) map[m.id] = p;
    }
    const sum = Object.values(map).reduce((a, b) => a + b, 0);
    return sum === parsedAddPaise ? map : null;
  }, [parsedAddPaise, multiPayer, payerId, members, payerAmounts]);

  return (
    <div className="app-shell">
      <aside className="desktop-rail" aria-label="Workspace navigation">
        <div className="wordmark" style={{ marginBottom: 12 }}>
          Auto Split
        </div>
        <button className={`rail-item ${tab === 'home' ? 'active' : ''}`} onClick={() => setTab('home')}>
          <i className="fa-solid fa-house" />
          <span>Home</span>
        </button>
        <button className={`rail-item ${tab === 'activity' ? 'active' : ''}`} onClick={() => setTab('activity')}>
          <i className="fa-solid fa-chart-simple" />
          <span>Activity</span>
        </button>
        <button className={`rail-item ${tab === 'balances' ? 'active' : ''}`} onClick={() => setTab('balances')}>
          <i className="fa-solid fa-scale-balanced" />
          <span>Balances</span>
        </button>
        <button className={`rail-item ${tab === 'bills' ? 'active' : ''}`} onClick={() => setTab('bills')}>
          <i className="fa-solid fa-building" />
          <span>Bills</span>
        </button>
        <button className={`rail-item ${tab === 'account' ? 'active' : ''}`} onClick={() => setTab('account')}>
          <i className="fa-solid fa-user" />
          <span>Account</span>
        </button>
        <button
          className="btn btn-primary"
          style={{ marginTop: 12 }}
          onClick={() => {
            setSaveError(null);
            setTab('add');
          }}
        >
          <i className="fa-solid fa-plus" />
          <span>Add expense</span>
        </button>
      </aside>

      <main
        onTouchStart={(e) => {
          const t = e.changedTouches[0];
          touchStartRef.current = { x: t.clientX, y: t.clientY };
        }}
        onTouchEnd={(e) => {
          const start = touchStartRef.current;
          touchStartRef.current = null;
          if (!start) return;
          const idx = primaryTabs.indexOf(tab);
          if (idx === -1) return;
          const dx = e.changedTouches[0].clientX - start.x;
          const dy = e.changedTouches[0].clientY - start.y;
          if (Math.abs(dx) > 64 && Math.abs(dx) > Math.abs(dy) * 1.4) {
            if (dx < 0 && idx < primaryTabs.length - 1) setTab(primaryTabs[idx + 1]);
            if (dx > 0 && idx > 0) setTab(primaryTabs[idx - 1]);
          }
        }}
      >
      {tab === 'home' && (
        <>
          <div className="wordmark-row">
            <span className="wordmark">Auto Split</span>
            <div style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
              <button
                className="btn btn-outline icon-btn"
                title="Refresh household ledger"
                aria-label="Refresh household ledger"
                onClick={() => loadHouseholdLedger(session)}
                disabled={loadingLedger}
              >
                <i className={`fa-solid fa-rotate-right ${loadingLedger ? 'fa-spin' : ''}`} />
              </button>
              <button className="btn btn-outline" onClick={() => setTab('bills')}>
                <i className="fa-solid fa-building" /> Bills
              </button>
              <button className="btn btn-outline" onClick={() => setTab('account')}>
                <i className="fa-solid fa-user" /> Account
              </button>
            </div>
          </div>
          <h1 className="headline">Overview</h1>

          {ledgerError && (
            <div className="error-box">
              <div>{ledgerError}</div>
              <div>
                <button className="btn btn-outline" onClick={() => loadHouseholdLedger(session)}>
                  Retry
                </button>
              </div>
            </div>
          )}

          {(hasLoadedOnce || !ledgerError) && (
            <div className="desktop-grid">
              <div>
                <GlassSegmented
                  options={['Day', 'Week', 'Month']}
                  value={(['DAY', 'WEEK', 'MONTH'] as SpendingPeriod[]).indexOf(period)}
                  aria-label="Spending period"
                  onChange={(idx) => {
                    const periods: SpendingPeriod[] = ['DAY', 'WEEK', 'MONTH'];
                    const next = periods[idx] ?? 'MONTH';
                    setPeriod(next);
                    setPeriodOffset(0);
                  }}
                />

                <div className="row-between" style={{ marginTop: 10 }}>
                  <button className="btn btn-outline" onClick={() => setPeriodOffset((o) => o - 1)}>
                    <i className="fa-solid fa-arrow-left" />
                  </button>
                  <span>{periodRange.label}</span>
                  <button
                    className="btn btn-outline"
                    disabled={periodOffset >= 0}
                    onClick={() => setPeriodOffset((o) => Math.min(0, o + 1))}
                  >
                    <i className="fa-solid fa-arrow-right" />
                  </button>
                </div>

                <div className="hero-card">
                  <div>
                    <div className="hero-label">Room spending</div>
                    <div className="hero-amount">
                      {!hasLoadedOnce && loadingLedger ? '—' : formatPaiseToRupees(roomSpendingPaise)}
                    </div>
                  </div>
                  <div>
                    <div className="hero-label">My share</div>
                    <div className="hero-subamount">
                      {!hasLoadedOnce && loadingLedger ? '—' : formatPaiseToRupees(mySharePaise)}
                    </div>
                  </div>
                </div>
              </div>

              <div>
                <h3 style={{ marginTop: 6 }}>
                  <i className="fa-solid fa-receipt" /> Recent expenses
                </h3>
                {periodExpenses.length === 0 ? (
                  <div className="card" style={{ textAlign: 'center' }}>
                    No expenses yet
                  </div>
                ) : (
                  periodExpenses.map((e) => (
                    <button
                      type="button"
                      className="solid-card clickable-card row-between"
                      key={e.id}
                      onClick={() => setSelectedExpense(e)}
                    >
                      <div>
                        <strong>{e.description}</strong>
                        <div style={{ fontSize: 13, color: 'var(--muted)' }}>
                          Paid by {formatMemberLabel(members, e.payerId, session.user.id)} · {e.purchaseDateIso}
                        </div>
                        {e.recordedById !== e.payerId && (
                          <div style={{ fontSize: 12, color: 'var(--muted)' }}>
                            Recorded by {formatMemberLabel(members, e.recordedById, session.user.id)}
                          </div>
                        )}
                      </div>
                      <div style={{ textAlign: 'right' }}>
                        <strong>{formatPaiseToRupees(e.amountPaise)}</strong>
                        <div style={{ fontSize: 12, color: 'var(--muted)' }}>
                          Your share: {formatPaiseToRupees(e.participantShares[session.user.id] ?? 0)}
                        </div>
                      </div>
                    </button>
                  ))
                )}
              </div>
            </div>
          )}
        </>
      )}

      {tab === 'add' && household && (
        <>
          <div className="row-between" style={{ marginBottom: 8 }}>
            <button className="btn btn-outline" onClick={() => setTab('home')}>
              <i className="fa-solid fa-arrow-left" /> Back
            </button>
            <span className="sync-status-chip">
              {household.name} · INR
            </span>
          </div>
          <h1 className="headline">Add expense</h1>
          {saveError && (
            <div className="error-box">
              <div>{saveError}</div>
              {saveError.includes('CONFLICT') && (
                <div>
                  <button
                    className="btn btn-outline"
                    type="button"
                    onClick={() => {
                      setSaveAttempt(createSaveAttempt());
                      setSaveError(null);
                    }}
                  >
                    Start new operation ID
                  </button>
                </div>
              )}
            </div>
          )}
          <div style={{ display: 'grid', gap: 12 }}>
            <GlassInput
              placeholder="What was it for?"
              value={desc}
              onChange={(e) => setDesc(e.target.value)}
            />
            <GlassInput
              inputMode="decimal"
              placeholder="Amount (₹)"
              value={amountInput}
              onChange={(e) => setAmountInput(e.target.value)}
            />
            <input
              className="input"
              type="date"
              value={purchaseDate}
              onChange={(e) => setPurchaseDate(e.target.value)}
            />
            <select className="input" value={payerId} onChange={(e) => setPayerId(e.target.value)}>
              {members.map((m) => (
                <option key={m.id} value={m.id}>
                  Paid by: {m.id === session.user.id ? 'You' : m.displayName}
                </option>
              ))}
            </select>
            <div className="card">
              <strong>Split between</strong>
              <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', marginTop: 8 }}>
                {members.map((m) => {
                  const selected = participantIds.includes(m.id);
                  return (
                    <button
                      key={m.id}
                      type="button"
                      className={`btn ${selected ? 'btn-tonal' : 'btn-outline'}`}
                      onClick={() =>
                        setParticipantIds((prev) =>
                          prev.includes(m.id) ? prev.filter((id) => id !== m.id) : [...prev, m.id]
                        )
                      }
                    >
                      {m.displayName}
                    </button>
                  );
                })}
              </div>
            </div>
            <div className="card">
              <div className="row-between">
                <strong>Split options ({splitMode})</strong>
                <button
                  type="button"
                  className="btn btn-outline"
                  onClick={() => setSplitOptionsOpen((o) => !o)}
                >
                  {splitOptionsOpen ? 'Hide' : 'Customize'}
                </button>
              </div>
              {splitOptionsOpen && (
                <div style={{ display: 'grid', gap: 10, marginTop: 12 }}>
                  <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
                    {(['EQUAL', 'EXACT', 'PERCENTAGE', 'SHARES', 'ITEMISED'] as SplitMode[]).map((m) => (
                      <button
                        key={m}
                        type="button"
                        className={`btn ${splitMode === m ? 'btn-tonal' : 'btn-outline'}`}
                        onClick={() => setSplitMode(m)}
                      >
                        {m}
                      </button>
                    ))}
                  </div>
                  {splitMode === 'EXACT' &&
                    members
                      .filter((m) => participantIds.includes(m.id))
                      .map((m) => (
                        <input
                          key={m.id}
                          className="input"
                          inputMode="decimal"
                          placeholder={`${m.displayName} exact ₹`}
                          value={exactInputs[m.id] ?? ''}
                          onChange={(e) => setExactInputs((p) => ({ ...p, [m.id]: e.target.value }))}
                        />
                      ))}
                  {splitMode === 'PERCENTAGE' &&
                    members
                      .filter((m) => participantIds.includes(m.id))
                      .map((m) => (
                        <input
                          key={m.id}
                          className="input"
                          inputMode="decimal"
                          placeholder={`${m.displayName} %`}
                          value={percentInputs[m.id] ?? ''}
                          onChange={(e) => setPercentInputs((p) => ({ ...p, [m.id]: e.target.value }))}
                        />
                      ))}
                  {splitMode === 'SHARES' &&
                    members
                      .filter((m) => participantIds.includes(m.id))
                      .map((m) => (
                        <input
                          key={m.id}
                          className="input"
                          inputMode="decimal"
                          placeholder={`${m.displayName} shares (e.g. 1)`}
                          value={weightInputs[m.id] ?? '1'}
                          onChange={(e) => setWeightInputs((p) => ({ ...p, [m.id]: e.target.value }))}
                        />
                      ))}
                  {splitMode === 'ITEMISED' && (
                    <div style={{ display: 'grid', gap: 8 }}>
                      {lineItems.map((li, idx) => (
                        <div key={li.id} className="solid-card" style={{ display: 'grid', gap: 6 }}>
                          <input
                            className="input"
                            placeholder={`Item ${idx + 1} name`}
                            value={li.name}
                            onChange={(e) =>
                              setLineItems((prev) =>
                                prev.map((x) => (x.id === li.id ? { ...x, name: e.target.value } : x))
                              )
                            }
                          />
                          <input
                            className="input"
                            inputMode="decimal"
                            placeholder="Price (₹)"
                            value={li.price}
                            onChange={(e) =>
                              setLineItems((prev) =>
                                prev.map((x) => (x.id === li.id ? { ...x, price: e.target.value } : x))
                              )
                            }
                          />
                          <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
                            {members.map((m) => {
                              const on = li.assigned.includes(m.id);
                              return (
                                <button
                                  key={m.id}
                                  type="button"
                                  className={`btn ${on ? 'btn-tonal' : 'btn-outline'}`}
                                  onClick={() =>
                                    setLineItems((prev) =>
                                      prev.map((x) =>
                                        x.id === li.id
                                          ? {
                                              ...x,
                                              assigned: on
                                                ? x.assigned.filter((id) => id !== m.id)
                                                : [...x.assigned, m.id]
                                            }
                                          : x
                                      )
                                    )
                                  }
                                >
                                  {m.displayName}
                                </button>
                              );
                            })}
                          </div>
                        </div>
                      ))}
                      <button
                        type="button"
                        className="btn btn-outline"
                        onClick={() =>
                          setLineItems((p) => [
                            ...p,
                            { id: `item-${p.length + 1}`, name: '', price: '', assigned: members.map((m) => m.id) }
                          ])
                        }
                      >
                        + Add item
                      </button>
                      <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 8 }}>
                        <input className="input" inputMode="decimal" placeholder="Tax ₹" value={taxInput} onChange={(e) => setTaxInput(e.target.value)} />
                        <input className="input" inputMode="decimal" placeholder="Delivery ₹" value={deliveryInput} onChange={(e) => setDeliveryInput(e.target.value)} />
                        <input className="input" inputMode="decimal" placeholder="Tip ₹" value={tipInput} onChange={(e) => setTipInput(e.target.value)} />
                        <input className="input" inputMode="decimal" placeholder="Discount ₹" value={discountInput} onChange={(e) => setDiscountInput(e.target.value)} />
                      </div>
                    </div>
                  )}
                  <label style={{ display: 'flex', gap: 8, alignItems: 'center' }}>
                    <input type="checkbox" checked={multiPayer} onChange={(e) => setMultiPayer(e.target.checked)} />
                    <span>Multiple payers</span>
                  </label>
                  {multiPayer &&
                    members.map((m) => (
                      <input
                        key={m.id}
                        className="input"
                        inputMode="decimal"
                        placeholder={`${m.displayName} paid ₹`}
                        value={payerAmounts[m.id] ?? ''}
                        onChange={(e) => setPayerAmounts((p) => ({ ...p, [m.id]: e.target.value }))}
                      />
                    ))}
                  <input
                    className="input"
                    placeholder="Category (e.g. Groceries)"
                    value={category}
                    onChange={(e) => setCategory(e.target.value)}
                  />
                  <input
                    className="input"
                    placeholder="Note (optional)"
                    value={notes}
                    onChange={(e) => setNotes(e.target.value)}
                  />
                </div>
              )}
            </div>
            {addShares && (
              <div className="solid-card">
                <strong>Calculated share preview</strong>
                {Object.entries(addShares).map(([uid, share]) => (
                  <div className="row-between" key={uid} style={{ marginTop: 6 }}>
                    <span>{formatMemberLabel(members, uid, session.user.id)}</span>
                    <strong>{formatPaiseToRupees(share)}</strong>
                  </div>
                ))}
              </div>
            )}
            <button
              className="btn btn-primary"
              disabled={!desc.trim() || !addShares || !resolvedPayerContribs || savingExpense}
              onClick={async () => {
                if (!addShares || !parsedAddPaise || !resolvedPayerContribs) return;
                setSavingExpense(true);
                setSaveError(null);
                const topPayer =
                  Object.entries(resolvedPayerContribs).sort((a, b) => b[1] - a[1])[0]?.[0] ?? payerId;
                const payerContribsPayload = Object.entries(resolvedPayerContribs).map(([user_id, paid_paise]) => ({
                  user_id,
                  paid_paise
                }));
                const { error } = await supabase!.rpc('create_expense_atomic', {
                  p_expense_id: saveAttempt.expenseId,
                  p_household_id: household.id,
                  p_client_operation_id: saveAttempt.clientOperationId,
                  p_description: desc.trim(),
                  p_amount_paise: parsedAddPaise,
                  p_payer_user_id: topPayer,
                  p_purchase_date: purchaseDate,
                  p_shares: Object.entries(addShares).map(([user_id, share_paise]) => ({
                    user_id,
                    share_paise
                  })),
                  p_split_mode: splitMode,
                  p_payer_contributions: payerContribsPayload,
                  p_category: category.trim() || 'General',
                  p_notes: notes.trim() || null
                });
                setSavingExpense(false);
                if (error) {
                  setSaveError(error.message);
                } else {
                  setDesc('');
                  setAmountInput('');
                  setSplitMode('EQUAL');
                  setMultiPayer(false);
                  setNotes('');
                  setPurchaseDate(localTodayIso(household.timezone));
                  setParticipantIds(members.map((m) => m.id));
                  setSaveAttempt(createSaveAttempt());
                  await loadHouseholdLedger(session);
                  setTab('home');
                }
              }}
            >
              {savingExpense ? 'Saving…' : 'Save expense'}
            </button>
          </div>
        </>
      )}

      {tab === 'activity' && (
        <>
          <div className="row-between" style={{ marginBottom: 4 }}>
            <h1 className="headline" style={{ marginBottom: 0 }}>Activity</h1>
            <button
              className="btn btn-outline icon-btn"
              title="Refresh activity"
              aria-label="Refresh activity"
              onClick={() => loadHouseholdLedger(session)}
              disabled={loadingLedger}
            >
              <i className={`fa-solid fa-rotate-right ${loadingLedger ? 'fa-spin' : ''}`} />
            </button>
          </div>
          <p style={{ color: 'var(--muted)', fontSize: 14, marginTop: 4 }}>
            Chronological record of shared purchases and repayments
          </p>
          {ledgerError && (
            <div className="error-box">
              <div>{ledgerError}</div>
              <div>
                <button className="btn btn-outline" onClick={() => loadHouseholdLedger(session)}>
                  Retry
                </button>
              </div>
            </div>
          )}
          {sortedActivity.length === 0 ? (
            <div className="card">No activity yet</div>
          ) : (
            sortedActivity.map((item) =>
              item.kind === 'purchase' ? (
                <button
                  type="button"
                  className="solid-card clickable-card row-between"
                  key={`purchase_${item.expense.id}`}
                  onClick={() => setSelectedExpense(item.expense)}
                >
                  <div>
                    <span className="pill-btn active" style={{ padding: '3px 8px', fontSize: 11 }}>
                      Purchase
                    </span>
                    <div style={{ marginTop: 6 }}>
                      <strong>{item.expense.description}</strong>
                    </div>
                    <div style={{ fontSize: 13, color: 'var(--muted)' }}>
                      Paid by {formatMemberLabel(members, item.expense.payerId, session.user.id)} ·{' '}
                      {item.expense.purchaseDateIso}
                    </div>
                    <div style={{ fontSize: 12, color: 'var(--muted)' }}>
                      Recorded by {formatMemberLabel(members, item.expense.recordedById, session.user.id)}
                    </div>
                  </div>
                  <div style={{ textAlign: 'right' }}>
                    <strong>{formatPaiseToRupees(item.expense.amountPaise)}</strong>
                    <div style={{ fontSize: 12, color: 'var(--muted)' }}>
                      Your share: {formatPaiseToRupees(item.expense.participantShares[session.user.id] ?? 0)}
                    </div>
                  </div>
                </button>
              ) : (
                <div className="solid-card row-between" key={`repayment_${item.settlement.id}`}>
                  <div>
                    <span className="pill-btn" style={{ padding: '3px 8px', fontSize: 11 }}>
                      Repayment ({item.settlement.status})
                    </span>
                    <div style={{ marginTop: 6 }}>
                      <strong>
                        {formatMemberLabel(members, item.settlement.fromUserId, session.user.id)} →{' '}
                        {formatMemberLabel(members, item.settlement.toUserId, session.user.id)}
                      </strong>
                    </div>
                    <div style={{ fontSize: 13, color: 'var(--muted)' }}>{item.dateIso}</div>
                  </div>
                  <strong>{formatPaiseToRupees(item.settlement.amountPaise)}</strong>
                </div>
              )
            )
          )}
        </>
      )}

      {tab === 'balances' && (
        <>
          <div className="row-between" style={{ marginBottom: 8 }}>
            <h1 className="headline" style={{ margin: 0 }}>Balances</h1>
            <button
              className={`btn ${simplifyDebts ? 'btn-tonal' : 'btn-outline'}`}
              onClick={() => setSimplifyDebts((s) => !s)}
            >
              {simplifyDebts ? 'Simplified plan' : 'Simplify debts'}
            </button>
          </div>
          {simplifyDebts && balances.simplifiedTransfers.length > 0 && (
            <div className="card" style={{ marginBottom: 12 }}>
              <strong>Suggested settlement plan</strong>
              {balances.simplifiedTransfers.map((t, i) => (
                <div className="row-between" key={i} style={{ marginTop: 8 }}>
                  <span>
                    {formatMemberLabel(members, t.fromMember.id, session.user.id)} →{' '}
                    {formatMemberLabel(members, t.toMember.id, session.user.id)}
                  </span>
                  <strong>{formatPaiseToRupees(t.amountPaise)}</strong>
                </div>
              ))}
            </div>
          )}
          {ledgerError ? (
            <div className="error-box">
              <div>{ledgerError}</div>
              <button className="btn btn-outline" onClick={() => loadHouseholdLedger(session)}>
                Retry
              </button>
            </div>
          ) : (
            <>
              <div className="card row-between">
                <div>
                  <div style={{ fontSize: 13, color: 'var(--muted)' }}>You owe</div>
                  <div style={{ fontSize: 26, fontWeight: 700 }}>
                    {loadingLedger
                      ? '—'
                      : formatPaiseToRupees(balances.youOwe.reduce((a, b) => a + b.amountPaise, 0))}
                  </div>
                </div>
                <i className="fa-solid fa-arrow-right" />
              </div>

              {balances.youOwe.map((b) => (
                <div className="solid-card row-between" key={b.member.id}>
                  <div>
                    <strong>{b.member.displayName}</strong>
                    <div style={{ fontSize: 13, color: 'var(--muted)' }}>
                      UPI: {b.member.upiId ?? 'Not added'}
                    </div>
                    <button
                      className="btn btn-outline"
                      style={{ marginTop: 6, padding: '4px 10px', fontSize: 12 }}
                      onClick={() => setWhyMember(b.member)}
                    >
                      Why this amount?
                    </button>
                  </div>
                  <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
                    <button
                      className="btn btn-tonal"
                      onClick={async () => {
                        if (!household) return;
                        await supabase!.rpc('report_settlement_atomic', {
                          p_settlement_id: crypto.randomUUID(),
                          p_household_id: household.id,
                          p_client_operation_id: crypto.randomUUID(),
                          p_to_user_id: b.member.id,
                          p_amount_paise: b.amountPaise,
                          p_payment_provider: 'UPI_MANUAL'
                        });
                        await loadHouseholdLedger(session);
                      }}
                    >
                      I've paid UPI {formatPaiseToRupees(b.amountPaise)}
                    </button>
                    <button
                      className="btn btn-outline"
                      onClick={async () => {
                        if (!household) return;
                        await supabase!.rpc('report_settlement_atomic', {
                          p_settlement_id: crypto.randomUUID(),
                          p_household_id: household.id,
                          p_client_operation_id: crypto.randomUUID(),
                          p_to_user_id: b.member.id,
                          p_amount_paise: b.amountPaise,
                          p_payment_provider: 'CASH'
                        });
                        await loadHouseholdLedger(session);
                      }}
                    >
                      Paid cash
                    </button>
                  </div>
                </div>
              ))}

              <div className="card row-between">
                <div>
                  <div style={{ fontSize: 13, color: 'var(--muted)' }}>Owed to you</div>
                  <div style={{ fontSize: 26, fontWeight: 700 }}>
                    {loadingLedger
                      ? '—'
                      : formatPaiseToRupees(balances.owedToYou.reduce((a, b) => a + b.amountPaise, 0))}
                  </div>
                </div>
                <i className="fa-solid fa-arrow-left" />
              </div>

              {balances.pendingSettlements.map((s) => (
                <div className="solid-card" key={s.id}>
                  <div className="row-between">
                    <strong>
                      {members.find((m) => m.id === s.fromUserId)?.displayName} paid{' '}
                      {formatPaiseToRupees(s.amountPaise)}
                    </strong>
                    <span>Awaiting confirmation</span>
                  </div>
                  {s.toUserId === session.user.id && (
                    <div style={{ display: 'flex', gap: 8, marginTop: 10 }}>
                      <button
                        className="btn btn-primary"
                        onClick={async () => {
                          await supabase!.rpc('confirm_settlement_atomic', {
                            p_settlement_id: s.id,
                            p_received: true
                          });
                          await loadHouseholdLedger(session);
                        }}
                      >
                        Received
                      </button>
                      <button
                        className="btn btn-outline"
                        onClick={async () => {
                          await supabase!.rpc('confirm_settlement_atomic', {
                            p_settlement_id: s.id,
                            p_received: false
                          });
                          await loadHouseholdLedger(session);
                        }}
                      >
                        Not received
                      </button>
                    </div>
                  )}
                </div>
              ))}

              {balances.youOwe.length === 0 &&
                balances.owedToYou.length === 0 &&
                balances.pendingSettlements.length === 0 && (
                  <div style={{ textAlign: 'center', marginTop: 28, color: 'var(--muted)' }}>
                    No balances yet
                  </div>
                )}
            </>
          )}
        </>
      )}

      {tab === 'bills' && household && (
        <>
          <div className="row-between" style={{ marginBottom: 8 }}>
            <button className="btn btn-outline" onClick={() => setTab('home')}>
              <i className="fa-solid fa-arrow-left" /> Back
            </button>
            <span className="sync-status-chip">{household.name} · Rent</span>
          </div>
          <h1 className="headline">Bills &amp; rent</h1>
          <div className="card">
            <div className="row-between">
              <strong>Monthly rent</strong>
              <span>{rentStatus}</span>
            </div>
            <div className="row-between" style={{ marginTop: 10 }}>
              <span>Your rent</span>
              <strong>{formatPaiseToRupees(household.monthlyRentPerPersonPaise)}</strong>
            </div>
            <div className="row-between" style={{ marginTop: 8 }}>
              <span>Room total</span>
              <strong>{formatPaiseToRupees(household.monthlyRentTotalPaise)}</strong>
            </div>
            {rentStatus === 'UNPAID' && (
              <button
                className="btn btn-tonal"
                style={{ width: '100%', marginTop: 12 }}
                onClick={async () => {
                  const ym = localTodayIso(household.timezone).slice(0, 7);
                  await supabase!.from('monthly_rent_status').upsert({
                    household_id: household.id,
                    user_id: session.user.id,
                    year_month: ym,
                    status: 'PAID',
                    amount_paise: household.monthlyRentPerPersonPaise,
                    paid_at: new Date().toISOString(),
                    popup_dismissed: true
                  });
                  await loadHouseholdLedger(session);
                }}
              >
                Mark my rent paid
              </button>
            )}
          </div>
        </>
      )}

      {tab === 'account' && household && (
        <>
          <h1 className="headline">Account & payment</h1>
          {accountMsg && <div className="card">{accountMsg}</div>}
          <div className="card" style={{ display: 'grid', gap: 10 }}>
            <strong>My UPI ID</strong>
            <input
              className="input"
              placeholder="name@bank"
              value={myUpiId}
              onChange={(e) => setMyUpiId(e.target.value)}
            />
            <button
              className="btn btn-tonal"
              onClick={async () => {
                await supabase!.from('payment_details').upsert({
                  user_id: session.user.id,
                  household_id: household.id,
                  upi_id: myUpiId.trim() || null
                });
                setAccountMsg('UPI ID updated.');
                await loadHouseholdLedger(session);
              }}
            >
              Save UPI ID
            </button>
          </div>
          <div className="card" style={{ display: 'grid', gap: 10 }}>
            <strong>Change password</strong>
            <input
              className="input"
              type="password"
              placeholder="New password"
              value={newPassword}
              onChange={(e) => setNewPassword(e.target.value)}
            />
            <button
              className="btn btn-outline"
              onClick={async () => {
                const { error } = await supabase!.auth.updateUser({ password: newPassword });
                setAccountMsg(error ? error.message : 'Password updated.');
                setNewPassword('');
              }}
            >
              Update password
            </button>
          </div>
          <button
            className="btn btn-outline"
            style={{ width: '100%', marginTop: 14 }}
            onClick={() => supabase!.auth.signOut()}
          >
            Sign out
          </button>
        </>
      )}

      </main>

      <GlassSheet
        open={Boolean(whyMember)}
        onClose={() => setWhyMember(null)}
        aria-label={whyMember ? `Why ${whyMember.displayName}` : 'Breakdown'}
      >
        {whyMember && (
          <div style={{ padding: '4px 4px 12px' }}>
            <div className="row-between" style={{ marginBottom: 12 }}>
              <h2 style={{ margin: 0 }}>Why this amount? · {whyMember.displayName}</h2>
              <GlassButton
                variant="glass"
                size="sm"
                aria-label="Close breakdown"
                onClick={() => setWhyMember(null)}
                icon={<i className="fa-solid fa-xmark" />}
              />
            </div>
            {expenses
              .map((exp) => {
                let impact = 0;
                for (const edge of computeExpensePairwiseEdges(exp)) {
                  if (edge.creditorId === session.user.id && edge.debtorId === whyMember.id) impact += edge.amountPaise;
                  if (edge.debtorId === session.user.id && edge.creditorId === whyMember.id) impact -= edge.amountPaise;
                }
                return { exp, impact };
              })
              .filter((x) => x.impact !== 0)
              .map(({ exp, impact }) => (
                <div className="row-between" key={exp.id} style={{ padding: '8px 0', borderBottom: '1px solid var(--border)' }}>
                  <div>
                    <strong>{exp.description}</strong>
                    <div style={{ fontSize: 12, color: 'var(--muted)' }}>
                      {exp.purchaseDateIso} · Bill {formatPaiseToRupees(exp.amountPaise)}
                    </div>
                  </div>
                  <strong>{impact >= 0 ? `+${formatPaiseToRupees(impact)}` : formatPaiseToRupees(impact)}</strong>
                </div>
              ))}
          </div>
        )}
      </GlassSheet>

      <GlassSheet
        open={Boolean(selectedExpense)}
        onClose={() => setSelectedExpense(null)}
        aria-label={selectedExpense?.description ?? 'Expense details'}
      >
        {selectedExpense && (
          <div style={{ padding: '4px 4px 12px' }}>
            <div className="row-between" style={{ marginBottom: 12 }}>
              <h2 style={{ margin: 0 }}>{selectedExpense.description}</h2>
              <GlassButton
                variant="glass"
                size="sm"
                aria-label="Close expense detail"
                onClick={() => setSelectedExpense(null)}
                icon={<i className="fa-solid fa-xmark" />}
              />
            </div>
            <div style={{ fontSize: 24, fontWeight: 700, marginBottom: 6 }}>
              {formatPaiseToRupees(selectedExpense.amountPaise)}
            </div>
            <div style={{ color: 'var(--muted)', fontSize: 14, marginBottom: 4 }}>
              Date: {selectedExpense.purchaseDateIso} · Paid by{' '}
              {formatMemberLabel(members, selectedExpense.payerId, session.user.id)}
            </div>
            <div style={{ color: 'var(--muted)', fontSize: 14, marginBottom: 14 }}>
              Recorded by {formatMemberLabel(members, selectedExpense.recordedById, session.user.id)}
            </div>
            <GlassCard padding="14px 16px" radius="18px" tint="#4C6752">
              <strong>Participant shares</strong>
              {Object.entries(selectedExpense.participantShares)
                .sort(([a], [b]) => a.localeCompare(b))
                .map(([uid, share]) => (
                  <div className="row-between" key={uid} style={{ marginTop: 8 }}>
                    <span>{formatMemberLabel(members, uid, session.user.id)}</span>
                    <strong>{formatPaiseToRupees(share)}</strong>
                  </div>
                ))}
            </GlassCard>
          </div>
        )}
      </GlassSheet>

      {tab !== 'add' && (
        <div className="floating-fab">
          <GlassButton
            variant="tinted-filled"
            tint="#4C6752"
            size="lg"
            aria-label="Add expense"
            icon={<i className="fa-solid fa-plus" />}
            onClick={() => {
              setSaveError(null);
              setTab('add');
            }}
          />
        </div>
      )}

      <div className="floating-glass-dock">
        <GlassNav
          aria-label="Primary navigation"
          activeIndex={Math.max(0, primaryTabs.indexOf(tab))}
          onChange={(idx) => setTab(primaryTabs[idx] ?? 'home')}
          items={[
            { label: 'Home', icon: <i className="fa-solid fa-house" /> },
            { label: 'Activity', icon: <i className="fa-solid fa-chart-simple" /> },
            { label: 'Balances', icon: <i className="fa-solid fa-scale-balanced" /> }
          ]}
        />
      </div>
    </div>
  );
}
