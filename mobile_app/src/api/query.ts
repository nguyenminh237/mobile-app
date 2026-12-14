export function withQuery(path: string, query: Record<string, string | number | boolean | undefined>): string {
  const params = Object.entries(query).filter(([, value]) => value !== undefined && value !== '')
    .map(([key, value]) => encodeURIComponent(key) + '=' + encodeURIComponent(String(value))).join('&');
  return params ? path + '?' + params : path;
}
