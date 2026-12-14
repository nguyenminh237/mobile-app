import {createContext, useContext, useState, useSyncExternalStore} from 'react';
import type {ReactNode} from 'react';
import {AdminApi} from './api/client';

const Context = createContext<AdminApi | null>(null);
export function AuthProvider({children}: {children: ReactNode}) {
  const [api] = useState(() => new AdminApi());
  return <Context value={api}>{children}</Context>;
}
export function useAuth() {
  const api = useContext(Context);
  if (!api) throw new Error('AuthProvider required');
  const state = useSyncExternalStore(api.subscribe, api.snapshot, api.snapshot);
  return {api, ...state};
}
