import { MemoryOAuthStorage } from './memory-oauth-storage';

describe('MemoryOAuthStorage', () => {
  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
  });

  it('keeps tokens out of local and session storage', () => {
    const s = new MemoryOAuthStorage();
    s.setItem('access_token', 'secret-at');
    s.setItem('id_token', 'secret-id');
    s.setItem('refresh_token', 'secret-rt');
    expect(s.getItem('access_token')).toBe('secret-at');
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
  });

  it('puts only nonce and PKCE_verifier in sessionStorage and clears them after exchange', () => {
    const s = new MemoryOAuthStorage();
    s.setItem('nonce', 'n');
    s.setItem('PKCE_verifier', 'v');
    s.setItem('access_token', 'at');
    expect(Object.keys(sessionStorage).sort()).toEqual(['PKCE_verifier', 'nonce']);
    expect(localStorage.length).toBe(0);
    s.clearTransient();
    expect(sessionStorage.length).toBe(0);
    expect(s.getItem('nonce')).toBeNull();
    expect(s.getItem('access_token')).toBe('at');
  });

  it('removeItem deletes values', () => {
    const s = new MemoryOAuthStorage();
    s.setItem('access_token', 'x');
    s.removeItem('access_token');
    expect(s.getItem('access_token')).toBeNull();
  });
});
