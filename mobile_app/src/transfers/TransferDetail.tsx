import { Text, View } from 'react-native';
import type { TransferResponse, WalletResponse } from '../api/contracts';
import { dateLabel } from '../components/LedgerUI';
import { colors, styles } from '../components/ui';
import { formatVnd } from '../wallets/money';

export function walletName(wallets: readonly WalletResponse[], id: string) {
  return wallets.find(wallet => wallet.id === id)?.name ?? 'Ví #' + id;
}
export function TransferDetail({ record, wallets }: { record: TransferResponse; wallets: WalletResponse[] }) {
  return <View style={[styles.card, { backgroundColor: colors.tint }]}>
    <Text accessibilityRole="header" style={styles.text}>Chuyển ví · {formatVnd(record.amount)}</Text>
    <Text style={styles.text}>{walletName(wallets, record.sourceWalletId)} → {walletName(wallets, record.destinationWalletId)}</Text>
    <Text style={styles.text}>{dateLabel(record.occurredOn)}</Text>
    {record.note && <Text style={styles.text}>{record.note}</Text>}
  </View>;
}
