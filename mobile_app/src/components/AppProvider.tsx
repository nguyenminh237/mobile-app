import React, { createContext, useContext, useEffect, useMemo, useState, useSyncExternalStore } from 'react';
import { AppState, Text, View } from 'react-native';
import * as SecureStore from 'expo-secure-store';
import * as Crypto from 'expo-crypto';
import { fetch as expoFetch } from 'expo/fetch';
import { getOrigin, environmentKey } from '../api/config';
import { HttpClient, fetchTransport } from '../api/http';
import { Session } from '../auth/session';
import { SessionStore, type KeyValueStore } from '../auth/session-store';
import { PendingCreationStore } from '../wallets/pending-creation-store';
import { WalletCreation } from '../wallets/create-wallet';
import { LedgerCreation } from '../transactions/ledger-creation';
import { LedgerCreationStore } from '../transactions/ledger-creation-store';
import { TransactionTemplateStore } from '../transactions/transaction-template-store';
import { LedgerRefresh } from '../transactions/ledger-refresh';
import { ScopedReads } from '../api/scoped-read';
import { WalletReturn } from '../savings/goal-form';
import { SavingsCreation } from '../savings/create-savings-record';
import { SavingsWriteStore } from '../savings/savings-write-store';
import { VoiceCache } from '../voice/voice-cache';
import { nativeRecording } from '../voice/recorder';
import { VoiceAnalysis } from '../voice/analysis';
import { parseVoice } from '../voice/api';
const secure: KeyValueStore = {
  getItem: key => SecureStore.getItemAsync(key),
  setItem: (key, value) => SecureStore.setItemAsync(key, value, { keychainAccessible: SecureStore.WHEN_UNLOCKED_THIS_DEVICE_ONLY }),
  deleteItem: key => SecureStore.deleteItemAsync(key),
};
function build() {
  const origin = getOrigin(), environment = environmentKey(origin);
  const session = new Session(new HttpClient(fetchTransport(origin, undefined, expoFetch)), new SessionStore(secure, `dacn2.session.${environment}`));
  const pendingStore = new PendingCreationStore(secure, environment);
  const ledgerStore = new LedgerCreationStore(secure, environment);
  const transactionTemplates = new TransactionTemplateStore(secure, environment, session);
  const scopedReads = new ScopedReads();
  const walletReturn = new WalletReturn();
  const savingsStore = new SavingsWriteStore(secure, origin);
  const ledgerRefresh = new LedgerRefresh(session, scopedReads);
  const voiceCache = new VoiceCache();
  const recording = nativeRecording(voiceCache);
  const voiceAnalysis = new VoiceAnalysis((file, hint, current, signal) => parseVoice(session, file, hint, current, signal, voiceCache.upload(file)),
    file => recording.discard(file));
  let epoch = session.epoch;
  session.subscribe(() => {
    if (epoch === session.epoch) return;
    epoch = session.epoch;
    scopedReads.clear();
    walletReturn.clear();
    ledgerRefresh.reset();
    voiceAnalysis.cancel();
    void recording.cancel();
  });
  return { session, pendingStore, ledgerStore, transactionTemplates, ledgerRefresh, scopedReads, walletReturn, savingsStore, origin,
    voiceCache, recording, voiceAnalysis };
}
type Services = ReturnType<typeof build>;
type Context = Services & { state: Session['state']; creation: WalletCreation; revision: number; ledger: LedgerCreation; ledgerRevision: number;
  savings: SavingsCreation; savingsRevision: number; changed: () => void };
const Context = createContext<Context | null>(null);
export function AppProvider({ children }: { children: React.ReactNode }) {
  const [initial] = useState(() => { try { return { services: build() }; } catch { return { services: null }; } });
  if (!initial.services) return <View style={{ padding: 30, marginTop: 60 }}><Text>Chưa cấu hình địa chỉ API hợp lệ. Đặt EXPO_PUBLIC_API_BASE_URL theo .env.example rồi khởi động lại Metro.</Text></View>;
  return <Connected services={initial.services}>{children}</Connected>;
}
function Connected({ services, children }: { services: Services; children: React.ReactNode }) {
  const { session } = services;
  const state = useSyncExternalStore(session.subscribe, session.snapshot, session.snapshot);
  const [revision, setRevision] = useState(0);
  const changed = React.useCallback(() => setRevision(n => n + 1), []);
  const creation = useMemo(() => new WalletCreation(session, services.pendingStore, () => Crypto.randomUUID(), changed,
    pending => services.ledgerRefresh.refresh(pending.key, { kind: 'wallet', walletIds: [pending.walletId!], months: [] })),
  [session, services, changed]);
  const [ledgerRevision, setLedgerRevision] = useState(0);
  const ledger = useMemo(() => new LedgerCreation(session, services.ledgerStore, () => Crypto.randomUUID(),
    services.ledgerRefresh.forCreation, () => setLedgerRevision(n => n + 1)), [session, services]);
  const [savingsRevision, setSavingsRevision] = useState(0);
  const savings = useMemo(() => new SavingsCreation(session, services.savingsStore, () => Crypto.randomUUID(),
    record => services.ledgerRefresh.forSavings(record.key, record.receipt!), () => setSavingsRevision(n => n + 1)), [session, services]);
  useEffect(() => {
    try { services.voiceCache.initialize(); } catch { /* the first recording retries initialization */ }
    void session.bootstrap();
  }, [services, session]);
  useEffect(() => {
    let previous = AppState.currentState;
    const listener = AppState.addEventListener('change', next => {
      const returning = previous === 'background' && next === 'active'; previous = next;
      if (returning && session.state.phase !== 'anonymous') void session.retryProfile(true);
    });
    return () => listener.remove();
  }, [session]);
  return <Context.Provider value={{ ...services, state, creation, revision, ledger, ledgerRevision, savings, savingsRevision, changed }}>{children}</Context.Provider>;
}
export function useApp() { const value = useContext(Context); if (!value) throw new Error('AppProvider required'); return value; }
