import { useState } from 'react'
import { useNavigate } from 'react-router'
import { useAuth } from '../context/AuthContext'
import { ApiError } from '../services/api'

export default function AuthPage() {
  const [tab, setTab] = useState('login')
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState(null)
  const [loginForm, setLoginForm] = useState({ email: '', password: '' })
  const [signupForm, setSignupForm] = useState({ name: '', email: '', password: '' })

  const { login, signup } = useAuth()
  const navigate = useNavigate()

  function describeError(err) {
    if (err instanceof ApiError) {
      const validationErrors = err.data?.errors
      if (Array.isArray(validationErrors) && validationErrors.length > 0) {
        return validationErrors.join(' ')
      }
      return err.message
    }
    return 'Something went wrong. Please try again.'
  }

  async function handleLogin(event) {
    event.preventDefault()
    setError(null)
    setSubmitting(true)
    try {
      await login(loginForm)
      navigate('/home')
    } catch (err) {
      setError(describeError(err))
    } finally {
      setSubmitting(false)
    }
  }

  async function handleSignup(event) {
    event.preventDefault()
    setError(null)
    setSubmitting(true)
    try {
      await signup(signupForm)
      navigate('/home')
    } catch (err) {
      setError(describeError(err))
    } finally {
      setSubmitting(false)
    }
  }

  function selectTab(name) {
    setTab(name)
    setError(null)
  }

  return (
    <div className="auth-page">
      <div className="row g-0 min-vh-100">
        <div className="col-lg-6 d-none d-lg-flex auth-brand">
          <div className="auth-brand-content">
            <div className="d-flex align-items-center gap-2 mb-5">
              <i className="bi bi-egg-fried fs-3"></i>
              <span className="auth-brand-name">Lunch Roulette</span>
            </div>
            <p className="auth-brand-tagline">&ldquo;Anything is fine&rdquo; ends here.</p>
            <p className="auth-brand-sub">
              Vote, close the round, go eat. Where your group eats together &mdash; decided in under two
              minutes, not twenty.
            </p>
          </div>
        </div>

        <div className="col-lg-6 d-flex align-items-center justify-content-center auth-form-panel">
          <div className="auth-card">
            <div className="d-lg-none d-flex align-items-center gap-2 mb-4">
              <i className="bi bi-egg-fried fs-4 text-danger"></i>
              <span className="auth-brand-name-sm">Lunch Roulette</span>
            </div>

            <ul className="nav nav-tabs auth-tabs mb-4">
              <li className="nav-item">
                <button
                  type="button"
                  className={`nav-link ${tab === 'login' ? 'active' : ''}`}
                  onClick={() => selectTab('login')}
                >
                  Log in
                </button>
              </li>
              <li className="nav-item">
                <button
                  type="button"
                  className={`nav-link ${tab === 'signup' ? 'active' : ''}`}
                  onClick={() => selectTab('signup')}
                >
                  Sign up
                </button>
              </li>
            </ul>

            {error && (
              <div className="alert alert-danger py-2" role="alert">
                {error}
              </div>
            )}

            {tab === 'login' ? (
              <form onSubmit={handleLogin} className="vstack gap-3">
                <div>
                  <label className="form-label small fw-semibold" htmlFor="login-email">
                    Email
                  </label>
                  <input
                    id="login-email"
                    type="email"
                    className="form-control"
                    required
                    value={loginForm.email}
                    onChange={(e) => setLoginForm({ ...loginForm, email: e.target.value })}
                  />
                </div>
                <div>
                  <label className="form-label small fw-semibold" htmlFor="login-password">
                    Password
                  </label>
                  <input
                    id="login-password"
                    type="password"
                    className="form-control"
                    required
                    value={loginForm.password}
                    onChange={(e) => setLoginForm({ ...loginForm, password: e.target.value })}
                  />
                </div>
                <button type="submit" className="btn btn-auth-primary" disabled={submitting}>
                  {submitting ? 'Logging in…' : 'Log in'}
                </button>
              </form>
            ) : (
              <form onSubmit={handleSignup} className="vstack gap-3">
                <div>
                  <label className="form-label small fw-semibold" htmlFor="signup-name">
                    Name
                  </label>
                  <input
                    id="signup-name"
                    type="text"
                    className="form-control"
                    placeholder="Priya Nair"
                    required
                    value={signupForm.name}
                    onChange={(e) => setSignupForm({ ...signupForm, name: e.target.value })}
                  />
                </div>
                <div>
                  <label className="form-label small fw-semibold" htmlFor="signup-email">
                    Email
                  </label>
                  <input
                    id="signup-email"
                    type="email"
                    className="form-control"
                    placeholder="priya@team42.com"
                    required
                    value={signupForm.email}
                    onChange={(e) => setSignupForm({ ...signupForm, email: e.target.value })}
                  />
                </div>
                <div>
                  <label className="form-label small fw-semibold" htmlFor="signup-password">
                    Password
                  </label>
                  <input
                    id="signup-password"
                    type="password"
                    className="form-control"
                    placeholder="At least 8 characters"
                    minLength={8}
                    required
                    value={signupForm.password}
                    onChange={(e) => setSignupForm({ ...signupForm, password: e.target.value })}
                  />
                </div>
                <button type="submit" className="btn btn-auth-primary" disabled={submitting}>
                  {submitting ? 'Creating account…' : 'Create account'}
                </button>
              </form>
            )}
          </div>
        </div>
      </div>
    </div>
  )
}
