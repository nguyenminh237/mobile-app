import { useEffect } from 'react';
import { BackHandler } from 'react-native';
import { WalletForm } from '../components/WalletForm';

const exit = () => { BackHandler.exitApp(); return true; };
export default function WalletSetup() {
  useEffect(() => {
    const subscription = BackHandler.addEventListener('hardwareBackPress', exit);
    return () => subscription.remove();
  }, []);
  return <WalletForm first onBack={exit} />;
}
