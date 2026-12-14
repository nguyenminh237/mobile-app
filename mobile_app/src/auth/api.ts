import type { HttpClient } from '../api/http';
import type { RegisterInput, LoginInput, TokenResponse, UserResponse } from '../api/contracts';
export const meRequest = { operation: 'getMe', method: 'GET', path: '/api/v1/me' } as const;
export function authApi(http: HttpClient) {
  return {
    register: (body: RegisterInput) => http.send<UserResponse>({ operation: 'register', method: 'POST', path: '/api/v1/auth/register', body: JSON.stringify(body) }),
    login: (body: LoginInput) => http.send<TokenResponse>({ operation: 'login', method: 'POST', path: '/api/v1/auth/login', body: JSON.stringify(body) }),
    refresh: (refreshToken: string) => http.send<TokenResponse>({ operation: 'refresh', method: 'POST', path: '/api/v1/auth/refresh', body: JSON.stringify({ refreshToken }) }),
    logout: (accessToken: string) => http.send<void>({ operation: 'logout', method: 'POST', path: '/api/v1/auth/logout', expectedStatus: 204 }, accessToken),
    getMe: (accessToken: string) => http.send<UserResponse>(meRequest, accessToken),
  };
}
