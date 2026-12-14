import type { Session } from '../auth/session';

export function voiceScope(session: Session, origin: string, focused: () => boolean) {
  const epoch = session.epoch, owner = session.state.user?.id;
  return {
    origin, owner, epoch,
    current: () => focused() && !!owner && session.state.phase === 'ready' &&
      session.epoch === epoch && session.state.user?.id === owner,
  };
}
