import type { Operation, Request, Transport } from './http';
import { ClientError } from './errors';

export type Fault = { operation: Operation; mode: 'before' | 'drop' | 'delay'; milliseconds?: number };
export function debugTransport(base: Transport, enabled: boolean) {
  let next: Fault | undefined;
  const counts: Partial<Record<Operation, number>> = {};
  const observed: { operation: Operation; status: number }[] = [];
  let epoch = 0;
  return {
    clear() {
      epoch++;
      next = undefined;
      for (const operation of Object.keys(counts) as Operation[]) delete counts[operation];
      observed.length = 0;
    },
    arm(fault: Fault) { if (enabled) next = fault; },
    snapshot: () => ({ counts: { ...counts }, observed: [...observed] }),
    transport: (async (request: Request, token?: string) => {
      const started = epoch;
      const fault = enabled && next?.operation === request.operation ? next : undefined;
      if (fault) next = undefined;
      if (fault?.mode === 'before') throw new ClientError('transport', 'Đã chặn trước khi gửi.');
      if (enabled) counts[request.operation] = (counts[request.operation] ?? 0) + 1;
      const response = await base(request, token);
      if (enabled && started === epoch) observed.push({ operation: request.operation, status: response.status });
      if (fault?.mode === 'drop') throw new ClientError('transport', 'Đã bỏ một phản hồi.');
      if (fault?.mode === 'delay') await new Promise(resolve => setTimeout(resolve, fault.milliseconds ?? 10000));
      return response;
    }) satisfies Transport,
  };
}
