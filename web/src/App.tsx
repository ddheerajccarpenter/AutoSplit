import { useEffect, useMemo, useState } from 'react';
import type { Session } from '@supabase/supabase-js';
import { isSupabaseConfigured, supabase } from './lib/supabaseClient';
import {
  computeBalances,
  dateRangeForPeriod,
  formatPaiseToRupees,
  parseRupeesToPaise,
  splitEquallyInPaise,
  type ExpenseRecord,
  type Member,
  type SettlementRecord,
  type SpendingPeriod
} from './lib/paise';

type Tab = 'home' | 'activity' | 'balances' | 'add' | 'account';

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
  const [period, setPeriod] = useState<SpendingPeriod>('MONTH');
  const [periodOffset, setPeriodOffset] = useState(0);

  const [loadingLedger, setLoadingLedger] = useState(false);
  const [ledgerError, setLedgerError] = useState<string | null>(null);
  const [household, setHousehold] = useState<HouseholdInfo | null>(null);
  const [members, setMembers] = useState<Member[]>([]);
  const [expenses, setExpenses] = useState<ExpenseRecord[]>([]);
  const [settlements, setSettlements] = useState<SettlementRecord[]>([]);
  const [rentStatus, setRentStatus] = useState<'UNPAID' | 'PAID'>('UNPAID');

  // Add Expense form state (blank initially)
  const [desc, setDesc] = useState('');
  const [amountInput, setAmountInput] = useState('');
  const [payerId, setPayerId] = useState('');
  const [purchaseDate, setPurchaseDate] = useState(() => new Date().toISOString().slice(0, 10));
  const [participantIds, setParticipantIds] = useState<string[]>([]);
  const [savingExpense, setSavingExpense] = useState(false);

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
        (expRes.data ?? []).map((e: any) => ({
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
          version: e.version,
          createdAt: e.created_at
        }))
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
          externalReference: s.external_reference,
          createdAt: s.created_at
        }))
      );

      const ym = new Date().toISOString().slice(0, 7);
      const currentRent = (rentRes.data ?? []).find((r: any) => r.year_month === ym);
      setRentStatus(currentRent?.status === 'PAID' ? 'PAID' : 'UNPAID');
    } catch (err: any) {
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

  const todayIso = new Date().toISOString().slice(0, 10);
  const periodRange = useMemo(
    () => dateRangeForPeriod(period, periodOffset, todayIso),
    [period, periodOffset, todayIso]
  );

  const periodExpenses = useMemo(
    () =>
      expenses.filter(
        (e) => e.purchaseDateIso >= periodRange.startIso && e.purchaseDateIso < periodRange.endExclusiveIso
      ),
    [expenses, periodRange]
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
    if (!session) return { youOwe: [], owedToYou: [], pendingSettlements: [] };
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

  const parsedAddPaise = parseRupeesToPaise(amountInput);
  const addShares =
    parsedAddPaise && participantIds.length > 0
      ? splitEquallyInPaise(
          parsedAddPaise,
          members.filter((m) => participantIds.includes(m.id)).map((m) => m.id)
        )
      : null;

  return (
    <div className="app-shell">
      {tab === 'home' && (
        <>
          <div className="wordmark-row">
            <span className="wordmark">Auto Split</span>
            <button className="btn btn-outline" onClick={() => setTab('account')}>
              <i className="fa-solid fa-user" /> Account
            </button>
          </div>
          <h1 className="headline">Overview</h1>

          <div className="pill-bar">
            {(['DAY', 'WEEK', 'MONTH'] as SpendingPeriod[]).map((p) => (
              <button
                key={p}
                className={`pill-btn ${period === p ? 'active' : ''}`}
                onClick={() => {
                  setPeriod(p);
                  setPeriodOffset(0);
                }}
              >
                {p[0] + p.slice(1).toLowerCase()}
              </button>
            ))}
          </div>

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

          {ledgerError && (
            <div className="error-box">
              <div>{ledgerError}</div>
              <button className="btn btn-outline" onClick={() => loadHouseholdLedger(session)}>
                Retry
              </button>
            </div>
          )}

          {!ledgerError && (
            <>
              <div className="hero-card">
                <div>
                  <div className="hero-label">Room spending</div>
                  <div className="hero-amount">
                    {loadingLedger ? '—' : formatPaiseToRupees(roomSpendingPaise)}
                  </div>
                </div>
                <div>
                  <div className="hero-label">My share</div>
                  <div className="hero-subamount">
                    {loadingLedger ? '—' : formatPaiseToRupees(mySharePaise)}
                  </div>
                </div>
              </div>

              <div className="card">
                <div className="row-between">
                  <strong>Monthly rent</strong>
                  <span>{rentStatus}</span>
                </div>
                <div className="row-between" style={{ marginTop: 10 }}>
                  <span>Your rent</span>
                  <strong>
                    {formatPaiseToRupees(household?.monthlyRentPerPersonPaise ?? 550000)}
                  </strong>
                </div>
                <div className="row-between" style={{ marginTop: 8 }}>
                  <span>Room total</span>
                  <strong>
                    {formatPaiseToRupees(household?.monthlyRentTotalPaise ?? 1650000)}
                  </strong>
                </div>
                {rentStatus === 'UNPAID' && household && (
                  <button
                    className="btn btn-tonal"
                    style={{ width: '100%', marginTop: 12 }}
                    onClick={async () => {
                      const ym = new Date().toISOString().slice(0, 7);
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

              <h3 style={{ marginTop: 18 }}>
                <i className="fa-solid fa-receipt" /> Recent expenses
              </h3>
              {periodExpenses.length === 0 ? (
                <div className="card" style={{ textAlign: 'center' }}>
                  No expenses yet
                </div>
              ) : (
                periodExpenses.map((e) => (
                  <div className="solid-card row-between" key={e.id}>
                    <div>
                      <strong>{e.description}</strong>
                      <div style={{ fontSize: 13, color: 'var(--muted)' }}>
                        {e.purchaseDateIso}
                      </div>
                    </div>
                    <strong>{formatPaiseToRupees(e.amountPaise)}</strong>
                  </div>
                ))
              )}
            </>
          )}
        </>
      )}

      {tab === 'add' && household && (
        <>
          <h1 className="headline">Add expense</h1>
          <div style={{ display: 'grid', gap: 12 }}>
            <input
              className="input"
              placeholder="What was it for?"
              value={desc}
              onChange={(e) => setDesc(e.target.value)}
            />
            <input
              className="input"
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
            {addShares && (
              <div className="solid-card">
                <strong>Calculated share preview</strong>
                {Object.entries(addShares).map(([uid, share]) => (
                  <div className="row-between" key={uid} style={{ marginTop: 6 }}>
                    <span>{members.find((m) => m.id === uid)?.displayName ?? 'Member'}</span>
                    <strong>{formatPaiseToRupees(share)}</strong>
                  </div>
                ))}
              </div>
            )}
            <button
              className="btn btn-primary"
              disabled={!desc.trim() || !addShares || savingExpense}
              onClick={async () => {
                if (!addShares) return;
                setSavingExpense(true);
                const { error } = await supabase!.rpc('create_expense_atomic', {
                  p_expense_id: crypto.randomUUID(),
                  p_household_id: household.id,
                  p_client_operation_id: crypto.randomUUID(),
                  p_description: desc.trim(),
                  p_amount_paise: parsedAddPaise,
                  p_payer_user_id: payerId,
                  p_purchase_date: purchaseDate,
                  p_shares: Object.entries(addShares).map(([user_id, share_paise]) => ({
                    user_id,
                    share_paise
                  }))
                });
                setSavingExpense(false);
                if (error) {
                  setLedgerError(error.message);
                } else {
                  setDesc('');
                  setAmountInput('');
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
          <h1 className="headline">Activity</h1>
          {expenses.length === 0 && settlements.length === 0 ? (
            <div className="card">No activity yet</div>
          ) : (
            <>
              {expenses.map((e) => (
                <div className="solid-card row-between" key={e.id}>
                  <div>
                    <span className="pill-btn active" style={{ padding: '3px 8px', fontSize: 11 }}>
                      Purchase
                    </span>
                    <div style={{ marginTop: 4 }}>
                      <strong>{e.description}</strong>
                    </div>
                    <div style={{ fontSize: 13, color: 'var(--muted)' }}>{e.purchaseDateIso}</div>
                  </div>
                  <strong>{formatPaiseToRupees(e.amountPaise)}</strong>
                </div>
              ))}
              {settlements.map((s) => (
                <div className="solid-card row-between" key={s.id}>
                  <div>
                    <span className="pill-btn" style={{ padding: '3px 8px', fontSize: 11 }}>
                      Repayment ({s.status})
                    </span>
                    <div style={{ marginTop: 4 }}>
                      <strong>
                        {members.find((m) => m.id === s.fromUserId)?.displayName} →{' '}
                        {members.find((m) => m.id === s.toUserId)?.displayName}
                      </strong>
                    </div>
                  </div>
                  <strong>{formatPaiseToRupees(s.amountPaise)}</strong>
                </div>
              ))}
            </>
          )}
        </>
      )}

      {tab === 'balances' && (
        <>
          <h1 className="headline">Balances</h1>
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
                  </div>
                  <button
                    className="btn btn-tonal"
                    onClick={async () => {
                      if (!household) return;
                      await supabase!.rpc('report_settlement_atomic', {
                        p_settlement_id: crypto.randomUUID(),
                        p_household_id: household.id,
                        p_client_operation_id: crypto.randomUUID(),
                        p_to_user_id: b.member.id,
                        p_amount_paise: b.amountPaise
                      });
                      await loadHouseholdLedger(session);
                    }}
                  >
                    I've paid {formatPaiseToRupees(b.amountPaise)}
                  </button>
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

      <nav className="floating-nav" aria-label="Primary navigation">
        <button className={`nav-item ${tab === 'home' ? 'active' : ''}`} onClick={() => setTab('home')}>
          <i className="fa-solid fa-house" />
          <span>Home</span>
        </button>
        <button className={`nav-item ${tab === 'activity' ? 'active' : ''}`} onClick={() => setTab('activity')}>
          <i className="fa-solid fa-chart-simple" />
          <span>Activity</span>
        </button>
        <button className={`nav-item ${tab === 'balances' ? 'active' : ''}`} onClick={() => setTab('balances')}>
          <i className="fa-solid fa-scale-balanced" />
          <span>Balances</span>
        </button>
        <button className={`nav-item ${tab === 'add' ? 'active' : ''}`} onClick={() => setTab('add')}>
          <i className="fa-solid fa-plus" />
          <span>Add</span>
        </button>
      </nav>
    </div>
  );
}
