import type { Goal, WalletResponse } from '../api/contracts';
import { ClientError, stale } from '../api/errors';
import type { Session } from '../auth/session';
import { assertLedgerContext, ledgerContext, type LedgerContext } from '../transactions/ledger-creation';
import { walletsApi } from '../wallets/api';
import { goalFields, type GoalFields } from './goal-form';
import { goalActions } from './goal-entry-form';
import { goalsApi } from './goals-api';

export type DesiredGoal = ({ type: 'update' } & GoalFields) | { type: 'archive' | 'restore' };
export type GoalChangeIntent = {
  goalId: string; walletId: string; version: number; desired: DesiredGoal; context: LedgerContext;
  cause: unknown; uncertain: boolean; current?: Goal; wallet?: WalletResponse;
};
export type GoalChangeResult =
  | { state: 'saved'; current: Goal; readError?: unknown }
  | { state: 'reconciling'; intent: GoalChangeIntent; error: unknown }
  | { state: 'review' | 'rejected'; intent: GoalChangeIntent; current: Goal; wallet: WalletResponse };

export class GoalChange {
  private writing = false;
  constructor(private session: Session, private synchronize: (current: Goal) => Promise<void>) {}
  async write(goal: Goal, wallet: WalletResponse, desired: DesiredGoal): Promise<GoalChangeResult> {
    const context = ledgerContext(this.session);
    if (this.writing) throw stale();
    const actions = goalActions(goal, wallet);
    if (!actions[desired.type === 'update' ? 'edit' : desired.type]) {
      throw new ClientError('api', 'Mục tiêu hoặc ví hiện tại không cho phép thao tác này.', 409);
    }
    if (desired.type === 'update') {
      const { value } = goalFields(desired);
      if (!value) throw new ClientError('api', 'Kiểm tra lại tên, số tiền đích và hạn.', 400);
      desired = { type: 'update', ...value };
    }
    this.writing = true;
    try {
      const api = goalsApi(this.session), { version } = goal;
      let current: Goal;
      try {
        current = desired.type === 'update' ? await api.updateGoal(goal.id, { ...desired, version })
          : desired.type === 'archive' ? await api.archiveGoal(goal.id, { version }) : await api.restoreGoal(goal.id, { version });
        if (current.id !== goal.id || current.walletId !== goal.walletId) throw new Error('Biên nhận không khớp mục tiêu.');
      } catch (cause) {
        assertLedgerContext(this.session, context);
        if (cause instanceof ClientError && cause.kind === 'api' && cause.status !== 409 && cause.status < 500) throw cause;
        const uncertain = !(cause instanceof ClientError) || cause.kind !== 'api' || cause.code === 'STALE_RESOURCE' || cause.status >= 500;
        return await this.reconcile({ goalId: goal.id, walletId: goal.walletId, version, desired, context, cause, uncertain });
      }
      return await this.confirm(current, context);
    } finally { this.writing = false; }
  }
  async reconcile(intent: GoalChangeIntent): Promise<GoalChangeResult> {
    const { context, goalId, walletId, desired } = intent;
    assertLedgerContext(this.session, context);
    const [goalResult, walletResult] = await Promise.allSettled([
      intent.current ?? goalsApi(this.session).getGoal(goalId),
      intent.wallet ?? walletsApi(this.session).getWallet(walletId),
    ]);
    assertLedgerContext(this.session, context);
    if (goalResult.status === 'fulfilled') intent.current = goalResult.value;
    if (walletResult.status === 'fulfilled') intent.wallet = walletResult.value;
    if (goalResult.status === 'rejected' || walletResult.status === 'rejected') {
      return { state: 'reconciling', intent, error: goalResult.status === 'rejected' ? goalResult.reason :
        walletResult.status === 'rejected' ? walletResult.reason : undefined };
    }
    const current = goalResult.value, wallet = walletResult.value;
    const achieved = desired.type === 'update' ? current.name === desired.name && current.targetAmount === desired.targetAmount &&
      current.deadline === desired.deadline : (current.archivedAt !== null) === (desired.type === 'archive');
    if (intent.uncertain && achieved) return this.confirm(current, context);
    return { state: intent.uncertain ? 'review' : 'rejected', current, wallet, intent };
  }
  private async confirm(current: Goal, context: LedgerContext): Promise<GoalChangeResult> {
    assertLedgerContext(this.session, context);
    let readError: unknown;
    try { await this.synchronize(current); } catch (error) { readError = error; }
    assertLedgerContext(this.session, context);
    return { state: 'saved', current, readError };
  }
}
