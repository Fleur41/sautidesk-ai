import { useQuery } from '@tanstack/react-query'
import { api } from './api'
import type { Business, Dashboard, User } from './types'

const RARELY_CHANGES = 5 * 60_000

export const useUser = () =>
  useQuery({ queryKey: ['me'], queryFn: () => api.get<User>('/auth/me'), staleTime: RARELY_CHANGES })

export const useBusiness = () =>
  useQuery({ queryKey: ['business'], queryFn: () => api.get<Business>('/business'), staleTime: RARELY_CHANGES })

export const useDashboard = () =>
  useQuery({ queryKey: ['dashboard'], queryFn: () => api.get<Dashboard>('/dashboard') })
