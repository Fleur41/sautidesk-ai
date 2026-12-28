import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Bell } from 'lucide-react'
import { useState } from 'react'
import { Button, Card, EmptyState, ErrorState, Loading, PageHeader, Pagination } from '../../components/ui'
import { api } from '../../lib/api'
import type { Notification, Page } from '../../lib/types'
import { NotificationRow } from './NotificationRow'

export default function NotificationsPage() {
  const [page, setPage] = useState(1)
  const client = useQueryClient()
  const list = useQuery({
    queryKey: ['notifications', 'list', page],
    queryFn: () => api.get<Page<Notification>>('/notifications', { page }),
    placeholderData: keepPreviousData,
  })
  const readAll = useMutation({
    mutationFn: () => api.post('/notifications/read-all'),
    onSuccess: () => client.invalidateQueries({ queryKey: ['notifications'] }),
  })

  return (
    <>
      <PageHeader title="Notifications" subtitle="Missed calls, bookings and callers who need a person.">
        <Button kind="secondary" loading={readAll.isPending} onClick={() => readAll.mutate()}>
          Mark all as read
        </Button>
      </PageHeader>
      <Card>
        {readAll.error && <ErrorState error={readAll.error} />}
        {list.isPending ? (
          <Loading />
        ) : list.isError ? (
          <ErrorState error={list.error} retry={list.refetch} />
        ) : list.data.total === 0 ? (
          <EmptyState icon={Bell} title="Nothing yet">
            Alerts appear here as calls and bookings come in.
          </EmptyState>
        ) : (
          <>
            <ul className="divide-y divide-line pb-4">
              {list.data.items.map((item) => (
                <NotificationRow key={item.id} item={item} />
              ))}
            </ul>
            <Pagination page={page} pageSize={list.data.page_size} total={list.data.total} onChange={setPage} />
          </>
        )}
      </Card>
    </>
  )
}
