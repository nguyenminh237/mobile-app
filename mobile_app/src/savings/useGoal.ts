import { useEffect, useState } from 'react';
import { useApp } from '../components/AppProvider';
import { useScopedRead } from '../components/useLedgerRead';
import { walletsApi } from '../wallets/api';
import { goalsApi } from './goals-api';

export function useGoal(id: string) {
  const { session } = useApp();
  const goal = useScopedRead('goal', [id], () => goalsApi(session).getGoal(id), !!id);
  const [known, setKnown] = useState<{ id: string; walletId: string }>();
  useEffect(() => {
    if (goal.data) setKnown({ id: goal.data.id, walletId: goal.data.walletId });
  }, [goal.data]);
  const walletId = goal.data?.walletId ?? (known?.id === id ? known.walletId : '');
  const wallet = useScopedRead('wallet', [walletId], () => walletsApi(session).getWallet(walletId), !!walletId);
  return { goal, wallet };
}
