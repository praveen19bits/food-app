import { api } from './api'

export const authService = {
  signup: ({ name, email, password }) => api.post('/auth/signup', { name, email, password }),
  login: ({ email, password }) => api.post('/auth/login', { email, password }),
  me: () => api.get('/auth/me')
}
