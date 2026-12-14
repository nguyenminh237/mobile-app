export function parseOrigin(value: string | undefined): string {
  if (!value) throw new Error('Chưa cấu hình EXPO_PUBLIC_API_BASE_URL.');
  const url = new URL(value);
  if (!['http:', 'https:'].includes(url.protocol) || url.username || url.password || url.search || url.hash || url.pathname !== '/') {
    throw new Error('Địa chỉ API phải là origin gồm http(s)://host:port.');
  }
  return url.origin;
}
// Collision-free encoding using only SecureStore-safe key characters.
export function environmentKey(origin: string): string {
  return Array.from(origin, c => c.codePointAt(0)!.toString(16)).join('-');
}
export function getOrigin() { return parseOrigin(process.env.EXPO_PUBLIC_API_BASE_URL); }
