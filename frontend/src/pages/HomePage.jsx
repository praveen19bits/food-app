import { useAuth } from '../context/AuthContext'

export default function HomePage() {
  const { user } = useAuth()

  return (
    <div className="container py-5">
      <div className="col-lg-6 mx-auto text-center">
        <i className="bi bi-check-circle-fill text-danger fs-1 mb-3 d-block"></i>
        <h1 className="display-6 mb-3">Welcome, {user?.name}!</h1>
        <p className="text-muted">
          You&rsquo;re signed in as <strong>{user?.email}</strong>. Groups, rounds and voting are on
          the way in later releases.
        </p>
      </div>
    </div>
  )
}
