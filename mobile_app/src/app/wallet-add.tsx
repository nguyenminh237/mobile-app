import { useLocalSearchParams, useNavigation, useRouter } from 'expo-router';
import { WalletForm } from '../components/WalletForm';
import { useApp } from '../components/AppProvider';

export default function WalletAdd() {
  const router = useRouter(), navigation = useNavigation();
  const { session, walletReturn } = useApp();
  const { goalDraft } = useLocalSearchParams<{ goalDraft?: string }>();
  const epoch = session.epoch;
  const fromGoal = !!goalDraft && walletReturn.matches(goalDraft, epoch);
  const back = () => { if (router.canGoBack()) router.back(); else router.replace('/wallets'); };
  return <WalletForm initialKind={fromGoal ? 'SAVINGS' : 'REGULAR'} onBack={back} onDone={id => {
    if (session.epoch !== epoch) return;
    if (fromGoal && id) walletReturn.complete(goalDraft, epoch, id);
    if (navigation.isFocused()) {
      if (fromGoal) back();
      else router.dismissTo('/wallets');
    }
  }} />;
}
