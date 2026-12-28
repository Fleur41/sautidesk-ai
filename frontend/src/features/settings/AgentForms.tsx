import { Checkbox, Field, inputStyle } from '../../components/ui'
import type { Agent, Business } from '../../lib/types'
import { SettingsForm } from './SettingsForm'

const areaStyle = `${inputStyle} py-2`
const ZONES = Intl.supportedValuesOf('timeZone')

export function GeneralForm({ agent, business }: { agent: Agent; business: Business }) {
  return (
    <SettingsForm record="agent" saved={agent}>
      {(values, set) => (
        <>
          <Checkbox
            label="The agent answers calls"
            hint="When this is off, callers go straight to your team's number. Without one, they hear that nobody can take the call."
            checked={values.enabled}
            onChange={(event) => set({ enabled: event.target.checked })}
          />
          <p className="rounded-lg bg-canvas p-3 text-sm">
            {business.twilio_number ? (
              <>
                Customers call <strong>{business.twilio_number}</strong>
              </>
            ) : (
              'No phone number is linked yet, so nobody can call the agent. The backend README explains how to link one.'
            )}
          </p>
          <Field label="Agent's name" hint="Callers hear this name.">
            <input className={inputStyle} required maxLength={60} value={values.agent_name} onChange={(event) => set({ agent_name: event.target.value })} />
          </Field>
          <Field label="Your team's phone number" hint="Callers who need a person are connected here. A number from another country needs its + code.">
            <input
              type="tel"
              className={inputStyle}
              minLength={5}
              maxLength={30}
              value={values.escalation_phone ?? ''}
              onChange={(event) => set({ escalation_phone: event.target.value || null })}
            />
          </Field>
          <Field label="Greeting in English" hint="Leave it empty for the standard greeting. Say that the caller is talking to an AI assistant.">
            <textarea
              className={areaStyle}
              rows={2}
              maxLength={400}
              placeholder={`Hello, thank you for calling ${business.name}. I'm ${values.agent_name}, the AI assistant. How can I help you?`}
              value={values.greeting}
              onChange={(event) => set({ greeting: event.target.value })}
            />
          </Field>
          <Field label="Greeting in Kiswahili" hint="Leave it empty for the standard greeting.">
            <textarea
              className={areaStyle}
              rows={2}
              maxLength={400}
              placeholder={`Habari, asante kwa kupiga simu ${business.name}. Mimi ni ${values.agent_name}, msaidizi wa AI. Naweza kukusaidia vipi?`}
              value={values.greeting_sw}
              onChange={(event) => set({ greeting_sw: event.target.value })}
            />
          </Field>
        </>
      )}
    </SettingsForm>
  )
}

export function KnowledgeForm({ agent }: { agent: Agent }) {
  return (
    <SettingsForm record="agent" saved={agent}>
      {(values, set) => (
        <Field label="What the agent should know" hint={`${values.knowledge.length.toLocaleString('en')} of 20,000 characters. The agent can tell callers anything written here, so leave out private details.`}>
          <textarea
            className={areaStyle}
            rows={10}
            maxLength={20000}
            placeholder="Parking, directions, house rules, what to bring…"
            value={values.knowledge}
            onChange={(event) => set({ knowledge: event.target.value })}
          />
        </Field>
      )}
    </SettingsForm>
  )
}

export function LanguageForm({ agent }: { agent: Agent }) {
  return (
    <SettingsForm record="agent" saved={agent}>
      {(values, set) => (
        <>
          <Checkbox
            label="Offer Kiswahili"
            hint="Callers can switch between English and Kiswahili during the call."
            checked={values.kiswahili_enabled}
            onChange={(event) =>
              set(event.target.checked ? { kiswahili_enabled: true } : { kiswahili_enabled: false, default_language: 'en' })
            }
          />
          <Field label="Language the call starts in">
            <select
              className={inputStyle}
              disabled={!values.kiswahili_enabled}
              value={values.default_language}
              onChange={(event) => set({ default_language: event.target.value as Agent['default_language'] })}
            >
              <option value="en">English</option>
              <option value="sw">Kiswahili</option>
            </select>
          </Field>
          <Field label="English voice" hint="You hear the voice on a real call. A preview is not possible here.">
            <select className={inputStyle} value={values.voice} onChange={(event) => set({ voice: event.target.value as Agent['voice'] })}>
              <option value="default">Standard</option>
              <option value="aoede">Aoede (Google)</option>
              <option value="joanna">Joanna (Amazon)</option>
            </select>
          </Field>
        </>
      )}
    </SettingsForm>
  )
}

export function BusinessForm({ business }: { business: Business }) {
  return (
    <SettingsForm record="business" saved={business}>
      {(values, set) => (
        <>
          <Field label="Business name">
            <input className={inputStyle} required maxLength={120} value={values.name} onChange={(event) => set({ name: event.target.value })} />
          </Field>
          <Field label="What the business does">
            <textarea className={areaStyle} rows={3} maxLength={5000} value={values.description} onChange={(event) => set({ description: event.target.value })} />
          </Field>
          <Field label="Address">
            <input className={inputStyle} maxLength={300} value={values.address} onChange={(event) => set({ address: event.target.value })} />
          </Field>
          <Field label="Contact phone number (optional)" hint="A number from another country needs its + code.">
            <input
              type="tel"
              className={inputStyle}
              minLength={5}
              maxLength={30}
              value={values.contact_phone ?? ''}
              onChange={(event) => set({ contact_phone: event.target.value || null })}
            />
          </Field>
        </>
      )}
    </SettingsForm>
  )
}

function NumberInput({ value, min, max, onChange }: { value: number; min: number; max: number; onChange: (value: number) => void }) {
  return (
    <input
      type="number"
      className={inputStyle}
      required
      min={min}
      max={max}
      value={Number.isNaN(value) ? '' : value}
      onChange={(event) => onChange(event.target.valueAsNumber)}
    />
  )
}

export function AdvancedForm({ business }: { business: Business }) {
  return (
    <SettingsForm record="business" saved={business}>
      {(values, set) => (
        <>
          <Field label="Timezone" hint="Opening hours and appointment times use this timezone.">
            <select className={inputStyle} value={values.timezone} onChange={(event) => set({ timezone: event.target.value })}>
              {(ZONES.includes(business.timezone) ? ZONES : [business.timezone, ...ZONES]).map((zone) => (
                <option key={zone}>{zone}</option>
              ))}
            </select>
          </Field>
          <Field label="Minutes between start times" hint="With 30, bookings can start at 9:00, 9:30, 10:00 and so on.">
            <NumberInput min={5} max={240} value={values.slot_minutes} onChange={(slot_minutes) => set({ slot_minutes })} />
          </Field>
          <Field label="Bookings at the same time" hint="How many customers you can serve at once.">
            <NumberInput min={1} max={100} value={values.capacity} onChange={(capacity) => set({ capacity })} />
          </Field>
          <Checkbox
            label="Alert the team about missed calls"
            hint="Callers who ask for a person always cause an alert."
            checked={values.notify_calls}
            onChange={(event) => set({ notify_calls: event.target.checked })}
          />
          <Checkbox
            label="Alert the team about bookings"
            hint="New, moved and cancelled appointments."
            checked={values.notify_bookings}
            onChange={(event) => set({ notify_bookings: event.target.checked })}
          />
        </>
      )}
    </SettingsForm>
  )
}
