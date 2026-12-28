// The parts of the backend's responses that the web app uses. See backend/app/schemas.

export type Page<T> = { items: T[]; total: number; page: number; page_size: number }
export type Language = 'en' | 'sw'

export type User = { id: string; email: string; full_name: string; role: string }
export type Business = {
  id: string
  name: string
  description: string
  address: string
  contact_phone: string | null
  timezone: string
  currency: string
  slot_minutes: number
  capacity: number
  twilio_number: string | null
  notify_calls: boolean
  notify_bookings: boolean
}
export type Agent = {
  enabled: boolean
  agent_name: string
  greeting: string
  greeting_sw: string
  default_language: Language
  kiswahili_enabled: boolean
  voice: 'default' | 'aoede' | 'joanna'
  knowledge: string
  escalation_phone: string | null
}
/** Monday is 0. Times look like "08:00:00". */
export type OpeningHours = { weekday: number; opens_at: string; closes_at: string }
export type Faq = { id: string; question: string; answer: string }
export type Customer = { id: string; name: string; phone: string; email: string | null }

export type CustomerProfile = Customer & {
  language: Language
  notes: string
  created_at: string
  total_calls: number
  last_call_at: string | null
}

export type Service = {
  id: string
  name: string
  description: string
  duration_minutes: number
  price: string | null
  active: boolean
}
export type AppointmentStatus = 'pending' | 'confirmed' | 'completed' | 'cancelled' | 'no_show'
export type Appointment = {
  id: string
  customer: Customer
  service: Service
  call_id: string | null
  starts_at: string
  ends_at: string
  status: AppointmentStatus
  source: 'staff' | 'agent'
  notes: string
  updated_at: string
}

export type CallStatus = 'in_progress' | 'completed' | 'escalated' | 'missed' | 'failed'
export type Call = {
  id: string
  from_number: string
  status: CallStatus
  language: Language
  started_at: string
  ended_at: string | null
  duration_seconds: number | null
  summary: string | null
  outcome: string | null
  escalation_reason: string | null
  customer: Customer | null
}
export type CallMessage = {
  id: number
  role: 'caller' | 'agent' | 'staff'
  text: string
  interrupted: boolean
  created_at: string
}
export type CallAction = { id: number; tool: string; succeeded: boolean; created_at: string }
export type CallDetail = Call & { messages: CallMessage[]; actions: CallAction[] }

export type Metric = { today: number; yesterday: number }
export type Dashboard = {
  agent_online: boolean
  agent_name: string
  total_calls: Metric
  answered_calls: Metric
  missed_calls: Metric
  bookings_made: Metric
  upcoming_this_week: number
  unread_notifications: number
  live_calls: Call[]
  recent_calls: Call[]
}

export type Totals = { calls: number; answered: number; missed: number; bookings: number }
export type Analytics = {
  days: (Totals & { day: string })[]
  totals: Totals
  previous_totals: Totals
  top_services: { service_id: string; name: string; bookings: number }[]
  bookings_by_status: Record<string, number>
  average_duration_seconds: number
  calls_by_language: Partial<Record<Language, number>>
  calls_by_outcome: Record<string, number>
}

export type Notification = {
  id: string
  type: string
  title: string
  body: string
  data: { call_id?: string; appointment_id?: string }
  read_at: string | null
  created_at: string
}
