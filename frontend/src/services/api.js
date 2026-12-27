import axios from 'axios';

export const API_URL =
  import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080';

const AUTH_STORAGE_KEY = 'krikbuzzAuth';

export function getStoredAuth() {
  try {
    const raw = localStorage.getItem(AUTH_STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw);
    if (parsed?.token && parsed?.user?.email) {
      return parsed;
    }
    return null;
  } catch {
    return null;
  }
}

export function saveStoredAuth(authData) {
  localStorage.setItem(AUTH_STORAGE_KEY, JSON.stringify(authData));
}

export function clearStoredAuth() {
  localStorage.removeItem(AUTH_STORAGE_KEY);
  localStorage.removeItem('krikbuzzGuest');
}

export function getWsBaseUrl() {
  return API_URL.replace(/^http/i, 'ws').replace(/\/+$/, '');
}

export const apiClient = axios.create({
  baseURL: API_URL,
});

apiClient.interceptors.request.use((config) => {
  const auth = getStoredAuth();
  if (auth?.token) {
    config.headers = config.headers || {};
    config.headers.Authorization = `Bearer ${auth.token}`;
  }
  return config;
});

export function extractErrorMessage(err, fallback) {
  return (
    err?.response?.data?.message ||
    err?.response?.data?.error ||
    err?.message ||
    fallback
  );
}
