import { useQuery, useQueryClient } from '@tanstack/react-query'
import { api } from './api'
import type { Agent, Business, CallDetail, Dashboard, Service, User } from './types'

const RARELY_CHANGES = 5 * 60_000

export const useUser = () =>
  useQuery({ queryKey: ['me'], queryFn: () => api.get<User>('/auth/me'), staleTime: RARELY_CHANGES })

export const useBusiness = () =>
  useQuery({ queryKey: ['business'], queryFn: () => api.get<Business>('/business'), staleTime: RARELY_CHANGES })

export const useAgent = () => useQuery({ queryKey: ['agent'], queryFn: () => api.get<Agent>('/agent') })

export const useServices = () =>
  useQuery({ queryKey: ['services'], queryFn: () => api.get<Service[]>('/services') })

/** Live updates add each new line to this while the call goes on. */
export const useCall = (id: string) =>
  useQuery({ queryKey: ['call', id], queryFn: () => api.get<CallDetail>(`/calls/${encodeURIComponent(id)}`) })

/** For after a change: fetch again everything shown under these keys. */
export function useRefresh() {
  const client = useQueryClient()
  return (...keys: string[]) => Promise.all(keys.map((key) => client.invalidateQueries({ queryKey: [key] })))
}

export const useDashboard = () =>
  useQuery({ queryKey: ['dashboard'], queryFn: () => api.get<Dashboard>('/dashboard') })
