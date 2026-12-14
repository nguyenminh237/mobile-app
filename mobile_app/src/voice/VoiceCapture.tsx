import { Image as NativeImage, ActivityIndicator, Pressable, StyleSheet, Text, View } from 'react-native';
import { Image } from 'expo-image';
import { LinearGradient } from 'expo-linear-gradient';
import { FinanceButton, FinanceNote, finance } from '../components/FinanceUI';
import { colors } from '../components/ui';
import type { Recording } from './recording';

const heights = [9, 16, 24, 31, 19, 13, 15, 18, 28, 40, 29, 16, 14, 15, 18, 25, 32, 24, 17, 13, 18, 26, 18, 16, 26, 20, 16, 11, 9, 6];

export function VoiceCapture({ snapshot, onRecord, onStop }: {
  snapshot: ReturnType<Recording['snapshot']>; onRecord: () => void; onStop: () => void;
}) {
  const running = snapshot.phase === 'recording';
  const waiting = snapshot.phase === 'opening' || snapshot.phase === 'permission' || snapshot.phase === 'closing';
  const clock = '00:' + Math.floor(snapshot.seconds).toString().padStart(2, '0');
  return <View style={{ gap: 18, flex: running ? 1 : undefined }}>
    <View style={layout.capture}>
      <Text style={[finance.text, layout.center]}>Nói một giao dịch mỗi lần</Text>
      <Pressable accessible={!running} accessibilityRole="button" accessibilityLabel="Bắt đầu ghi âm"
        accessibilityState={{ disabled: waiting || running }} disabled={waiting || running || snapshot.permission?.canAskAgain === false && !snapshot.permission.granted}
        onPress={onRecord} style={layout.outerMic}>
        <View style={layout.middleMic}>
          <LinearGradient colors={['#00988b', '#007e73']} start={{ x: 0, y: 0 }} end={{ x: 1, y: 0 }} style={layout.mic}>
            <Image source={require('../../assets/voice/record-mic.svg')} style={{ width: 60, height: 60 }} accessible={false} />
          </LinearGradient>
        </View>
      </Pressable>
      <View accessibilityElementsHidden importantForAccessibility="no-hide-descendants" style={layout.wave}>
        {heights.map((height, i) => <View key={i} style={{ height, flex: 1, maxWidth: 5, borderRadius: 3,
          backgroundColor: running && i < Math.max(1, snapshot.seconds) ? '#00a492' : '#d8dbe1' }} />)}
      </View>
      <Text accessibilityLabel={`Đã ghi ${Math.floor(snapshot.seconds)} giây, tối đa 30 giây`} style={[finance.text, layout.center]}>
        <Text style={{ color: colors.primary, fontWeight: '700' }}>{clock}</Text> / 00:30
      </Text>
    </View>
    <View style={[finance.note, { backgroundColor: '#dff2ee' }]}>
      <Image source={require('../../assets/voice/example-chat.svg')} style={{ width: 22, height: 22 }} accessible={false} />
      <Text style={[finance.body, { flex: 1 }]}>Ví dụ: Hôm nay ăn trưa hết 50 nghìn</Text>
    </View>
    {running ? <FinanceButton compact title="Dừng ghi âm" icon="voice-stop" onPress={onStop} />
      : snapshot.permission?.canAskAgain === false && !snapshot.permission.granted ? null
        : <FinanceButton title="Bắt đầu ghi âm" busy={waiting} onPress={onRecord} />}
  </View>;
}

export function VoiceProcessing() {
  return <>
    <View style={layout.processingBar}><View style={layout.processingBarFill} /></View>
    <View style={layout.processingArt} accessible={false}>
      <NativeImage source={require('../../assets/voice/processing.png')} resizeMode="stretch"
        style={{ position: 'absolute', width: 1774, height: 887, left: -607, top: -234 }} />
    </View>
    <Text accessibilityRole="header" style={[finance.heading, layout.center]}>Đang xử lý giọng nói</Text>
    <View style={layout.steps}>
      <View style={layout.stepLine} />
      <View style={layout.step}><View style={[layout.stepDot, { backgroundColor: '#12b65d' }]}>
        <Image source={require('../../assets/voice/processing-check.svg')} style={{ width: 20, height: 20 }} accessible={false} />
      </View><Text style={finance.text}>Đã chuẩn bị âm thanh</Text></View>
      <View style={layout.step}><View style={[layout.stepDot, layout.stepActive]}><ActivityIndicator color={colors.primary} /></View>
        <Text style={[finance.text, { fontWeight: '700' }]}>Đang gửi và nhận dạng</Text></View>
      <View style={layout.step}><View style={[layout.stepDot, { borderWidth: 1.5, borderColor: colors.border }]} />
        <Text style={finance.text}>Tạo bản nháp</Text></View>
    </View>
    <View style={{ marginTop: 16 }}><FinanceNote>Giao dịch chưa được lưu.</FinanceNote></View>
  </>;
}

const layout = StyleSheet.create({
  center: { textAlign: 'center' },
  capture: { alignItems: 'center', gap: 22, paddingTop: 20, paddingBottom: 10 },
  outerMic: { alignItems: 'center', justifyContent: 'center', width: 224, height: 224, borderRadius: 112, backgroundColor: '#dff5f3' },
  middleMic: { alignItems: 'center', justifyContent: 'center', width: 178, height: 178, borderRadius: 89, backgroundColor: '#b6e6e1' },
  mic: { alignItems: 'center', justifyContent: 'center', width: 132, height: 132, borderRadius: 66 },
  wave: { width: '100%', maxWidth: 330, height: 40, flexDirection: 'row', justifyContent: 'center', alignItems: 'center', gap: 5, paddingHorizontal: 8 },
  processingBar: { height: 10, borderRadius: 5, backgroundColor: '#dce1e6' },
  processingBarFill: { height: 10, width: '35%', borderRadius: 5, backgroundColor: '#00a492' },
  processingArt: { width: 128, height: 128, alignSelf: 'center', overflow: 'hidden', borderRadius: 32, marginTop: 38, marginBottom: 6 },
  steps: { marginHorizontal: 26, paddingVertical: 20, gap: 26 },
  stepLine: { position: 'absolute', top: 34, bottom: 34, width: 2, left: 14, backgroundColor: '#bfded9' },
  step: { flexDirection: 'row', alignItems: 'center', gap: 20 },
  stepDot: { width: 30, height: 30, borderRadius: 15, alignItems: 'center', justifyContent: 'center', backgroundColor: colors.background },
  stepActive: { borderWidth: 1.5, borderColor: colors.primary },
});
