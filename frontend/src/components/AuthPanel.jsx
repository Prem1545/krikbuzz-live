import { useState } from 'react';
import {
  apiClient,
  extractErrorMessage,
  saveStoredAuth,
} from '../services/api';

function AuthPanel({ auth, onAuthSuccess, onLogout, matchSlug, onSimulated }) {
  const [mode, setMode] = useState('login');
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [simLoading, setSimLoading] = useState(false);
  const [simFeedback, setSimFeedback] = useState('');

  async function handleSubmit(event) {
    event.preventDefault();
    setError('');

    const cleanEmail = email.trim().toLowerCase();
    const cleanName = name.trim();

    if (mode === 'signup' && (cleanName.length < 2 || cleanName.length > 50)) {
      setError('Name must be between 2 and 50 characters.');
      return;
    }

    if (!cleanEmail || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(cleanEmail)) {
      setError('Please enter a valid email address.');
      return;
    }

    if (!password || password.length < 8) {
      setError('Password must be at least 8 characters.');
      return;
    }

    try {
      setLoading(true);
      const endpoint =
        mode === 'signup' ? '/api/auth/signup' : '/api/auth/login';
      const payload =
        mode === 'signup'
          ? { name: cleanName, email: cleanEmail, password }
          : { email: cleanEmail, password };

      const response = await apiClient.post(endpoint, payload);
      saveStoredAuth(response.data);
      onAuthSuccess(response.data);
      setName('');
      setPassword('');
      setError('');
    } catch (err) {
      setError(
        extractErrorMessage(
          err,
          mode === 'signup'
            ? 'Unable to create account. Please try again.'
            : 'Invalid email or password.'
        )
      );
    } finally {
      setLoading(false);
    }
  }

  async function handleAdminSimulate() {
    if (!matchSlug || simLoading) return;
    setSimLoading(true);
    setSimFeedback('');
    try {
      const response = await apiClient.post(
        `/api/matches/${matchSlug}/simulate`
      );
      setSimFeedback(response.data?.message || 'Simulated delivery.');
      if (onSimulated) onSimulated();
    } catch (err) {
      setSimFeedback(
        extractErrorMessage(err, 'Unable to trigger delivery.')
      );
    } finally {
      setSimLoading(false);
    }
  }

  if (auth?.user) {
    const displayName = auth.user.name || auth.user.username;
    const isAdmin = auth.user.role === 'ADMIN';

    return (
      <section className="guest-section" aria-label="Account status">
        <div className="guest-welcome">
          <div>
            <h3>Welcome back, {displayName}!</h3>
            <p>
              Signed in as {auth.user.email} · Ready for live predictions,
              fan chat, and leaderboard scoring.
            </p>
          </div>

          <div className="d-flex align-items-center flex-wrap gap-2">
            <span
              className={`badge ${
                isAdmin ? 'text-bg-warning' : 'text-bg-success'
              }`}
            >
              <i className="bi bi-shield-check me-1"></i>
              {auth.user.role}
            </span>

            {isAdmin && matchSlug && (
              <button
                type="button"
                className="btn btn-sm btn-warning fw-semibold"
                onClick={handleAdminSimulate}
                disabled={simLoading}
              >
                {simLoading ? 'Simulating...' : 'Simulate Ball'}
              </button>
            )}

            <button
              type="button"
              className="btn btn-sm btn-outline-secondary"
              onClick={onLogout}
            >
              <i className="bi bi-box-arrow-right me-1"></i>
              Sign Out
            </button>
          </div>
        </div>

        {simFeedback && (
          <div className="section-label mt-2" role="status">
            {simFeedback}
          </div>
        )}
      </section>
    );
  }

  return (
    <section className="guest-section" aria-label="Fan authentication">
      <div className="auth-panel-header">
        <div>
          <h3>Join Krikbuzz Live</h3>
          <p>
            Sign in or create a fan account to submit over predictions and join
            the live fan chat.
          </p>
        </div>

        <div className="d-flex gap-2" role="group" aria-label="Authentication mode">
          <button
            type="button"
            className={`btn btn-sm ${
              mode === 'login' ? 'btn-primary-custom' : 'btn-outline-custom'
            }`}
            onClick={() => {
              setMode('login');
              setError('');
            }}
          >
            Sign In
          </button>
          <button
            type="button"
            className={`btn btn-sm ${
              mode === 'signup' ? 'btn-primary-custom' : 'btn-outline-custom'
            }`}
            onClick={() => {
              setMode('signup');
              setError('');
            }}
          >
            Sign Up
          </button>
        </div>
      </div>

      <form className="auth-form-grid mt-3" onSubmit={handleSubmit} noValidate>
        {mode === 'signup' && (
          <div>
            <label htmlFor="auth-name" className="visually-hidden">
              Name
            </label>
            <input
              id="auth-name"
              type="text"
              className="guest-input w-100"
              placeholder="Your fan name"
              value={name}
              onChange={(e) => {
                setName(e.target.value);
                setError('');
              }}
              minLength={2}
              maxLength={50}
              required
            />
          </div>
        )}

        <div>
          <label htmlFor="auth-email" className="visually-hidden">
            Email
          </label>
          <input
            id="auth-email"
            type="email"
            className="guest-input w-100"
            placeholder="Email address"
            value={email}
            onChange={(e) => {
              setEmail(e.target.value);
              setError('');
            }}
            required
          />
        </div>

        <div>
          <label htmlFor="auth-password" className="visually-hidden">
            Password
          </label>
          <input
            id="auth-password"
            type="password"
            className="guest-input w-100"
            placeholder="Password (min 8 chars)"
            value={password}
            onChange={(e) => {
              setPassword(e.target.value);
              setError('');
            }}
            minLength={8}
            required
          />
        </div>

        <button
          type="submit"
          className="guest-button"
          disabled={loading}
        >
          {loading
            ? mode === 'signup'
              ? 'Creating account...'
              : 'Signing in...'
            : mode === 'signup'
              ? 'Create Fan Account'
              : 'Sign In'}
        </button>
      </form>

      {error && (
        <div className="guest-error mt-2" role="alert">
          <i className="bi bi-exclamation-circle me-1"></i>
          {error}
        </div>
      )}
    </section>
  );
}

export default AuthPanel;
