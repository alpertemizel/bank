import { CalendarClock, Plus, RefreshCw } from 'lucide-react'
import { useEffect, useState, type FormEvent } from 'react'
import { errorMessage } from '../api/client'
import type { Environment } from '../api/environments'
import type { NameValue } from '../api/explorer'
import { getRun } from '../api/runs'
import {
  createSchedule,
  deleteSchedule,
  listSchedules,
  previewCron,
  updateSchedule,
  type CronPreview,
  type Schedule,
  type ScheduleRequest,
  type ScheduleStatus,
} from '../api/schedules'
import { listTestSuites, type SuiteRunResponse, type TestSuite } from '../api/testSuites'
import KeyValueEditor from './KeyValueEditor'
import SuiteRunResult from './SuiteRunResult'

type Props = {
  projectId: number
  environments: Environment[]
}

// Cron yazmayı bilmeyen için hazır seçenekler. Değer Spring'in 6 alanlı biçimi:
// saniye dakika saat gün ay haftanın-günü.
const presets: { label: string; cron: string }[] = [
  { label: 'Her gece 02:00', cron: '0 0 2 * * *' },
  { label: 'Hafta içi 08:30', cron: '0 30 8 * * MON-FRI' },
  { label: 'Her saat başı', cron: '0 0 * * * *' },
  { label: '6 saatte bir', cron: '0 0 0/6 * * *' },
  { label: 'Her pazartesi 07:00', cron: '0 0 7 * * MON' },
]

const statusLabels: Record<ScheduleStatus, { text: string; badge: string }> = {
  PASSED: { text: 'GEÇTİ', badge: 'badge-subtle-success' },
  FAILED: { text: 'KALDI', badge: 'badge-subtle-danger' },
  ERROR: { text: 'ÇALIŞAMADI', badge: 'badge-subtle-warning' },
}

// Intl: tarayıcının yerleşik uluslararasılaştırma API'si. Kullanıcının bilgisayarının saat dilimini verir.
const browserTimeZone = Intl.DateTimeFormat().resolvedOptions().timeZone
// Set ile tekrarları atıyoruz (tarayıcı zaten İstanbul'daysa listede iki kez görünmesin).
const timeZones = [...new Set([browserTimeZone, 'Europe/Istanbul', 'UTC'])]

function formatTime(iso: string | null, timeZone?: string): string {
  if (iso === null) return '—'
  return new Date(iso).toLocaleString('tr-TR', { timeZone, dateStyle: 'medium', timeStyle: 'short' })
}

// Zamanlanmış çalıştırma: bir takımı seçilen ortamda, cron ifadesine göre otomatik çalıştırır
// (ör. "PayHub regresyonu her gece 02:00'de DEV'de"). Sonuçlar normal çalıştırmalar gibi geçmişe düşer.
// Zamanlayıcı backend'de çalışır; bu ekran yalnızca zamanlamaları yönetir ve son durumlarını gösterir.
export default function SchedulesSection({ projectId, environments }: Props) {
  const [schedules, setSchedules] = useState<Schedule[]>([])
  const [suites, setSuites] = useState<TestSuite[]>([])
  const [error, setError] = useState<string | null>(null)
  const [refreshing, setRefreshing] = useState(false)

  // Form
  const [formOpen, setFormOpen] = useState(false)
  const [editingId, setEditingId] = useState<number | null>(null)
  const [name, setName] = useState('')
  const [suiteId, setSuiteId] = useState<number | null>(null)
  const [environmentId, setEnvironmentId] = useState<number | null>(null)
  const [cron, setCron] = useState(presets[0].cron)
  const [timeZone, setTimeZone] = useState(browserTimeZone)
  const [variables, setVariables] = useState<NameValue[]>([])
  const [enabled, setEnabled] = useState(true)
  const [saving, setSaving] = useState(false)

  // Cron önizlemesi: ya sonraki çalışma zamanları ya da ifadenin neden geçersiz olduğu.
  const [preview, setPreview] = useState<CronPreview | null>(null)
  const [previewError, setPreviewError] = useState<string | null>(null)

  // Son çalışmanın ayrıntısı (geçmişten okunur).
  const [shown, setShown] = useState<SuiteRunResponse | null>(null)

  const selectedSuiteId = suites.some((s) => s.id === suiteId) ? suiteId : suites[0]?.id ?? null
  const selectedEnvId = environments.some((e) => e.id === environmentId) ? environmentId : environments[0]?.id ?? null
  const zoneOptions = timeZones.includes(timeZone) ? timeZones : [timeZone, ...timeZones]

  // İki liste birbirinden bağımsız; aynı anda iste (bkz. ProjectDetailPage'deki Promise.all açıklaması).
  function loadBoth(id: number) {
    return Promise.all([listSchedules(id), listTestSuites(id)])
  }

  async function refresh() {
    const [loadedSchedules, loadedSuites] = await loadBoth(projectId)
    setSchedules(loadedSchedules)
    setSuites(loadedSuites)
  }

  useEffect(() => {
    loadBoth(projectId)
      .then(([loadedSchedules, loadedSuites]) => {
        setSchedules(loadedSchedules)
        setSuites(loadedSuites)
      })
      .catch((e) => setError(errorMessage(e)))
  }, [projectId])

  // Kullanıcı cron yazarken her tuşta istek atmamak için 400 ms bekliyoruz ("debounce"). Bu sürede yeni bir
  // tuşa basılırsa temizleme fonksiyonu (return) bekleyen zamanlayıcıyı ve yoldaki isteği iptal eder.
  useEffect(() => {
    if (!formOpen) return
    const controller = new AbortController()
    const timer = setTimeout(() => {
      previewCron(cron, timeZone, controller.signal)
        .then((result) => {
          setPreview(result)
          setPreviewError(null)
        })
        .catch((e) => {
          if (controller.signal.aborted) return // iptal edilen istek hata sayılmaz
          setPreview(null)
          setPreviewError(errorMessage(e))
        })
    }, 400)
    return () => {
      clearTimeout(timer)
      controller.abort()
    }
  }, [cron, timeZone, formOpen])

  async function handleRefresh() {
    setRefreshing(true)
    try {
      await refresh()
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setRefreshing(false)
    }
  }

  function openNew() {
    setEditingId(null)
    setName('')
    setSuiteId(null)
    setEnvironmentId(null)
    setCron(presets[0].cron)
    setTimeZone(browserTimeZone)
    setVariables([])
    setEnabled(true)
    setFormOpen(true)
    setError(null)
    // Takım listesi bu bölüm açıldıktan sonra değişmiş olabilir (yeni takım eklendi).
    void listTestSuites(projectId).then(setSuites).catch(() => {})
  }

  function startEdit(schedule: Schedule) {
    setEditingId(schedule.id)
    setName(schedule.name)
    setSuiteId(schedule.suiteId)
    setEnvironmentId(schedule.environmentId)
    setCron(schedule.cron)
    setTimeZone(schedule.timeZone)
    setVariables(Object.entries(schedule.variables).map(([n, v]) => ({ name: n, value: v })))
    setEnabled(schedule.enabled)
    setFormOpen(true)
    setError(null)
  }

  function closeForm() {
    setFormOpen(false)
    setEditingId(null)
    setPreview(null)
    setPreviewError(null)
  }

  async function handleSubmit(event: FormEvent) {
    event.preventDefault()
    if (selectedSuiteId === null || selectedEnvId === null) return
    setSaving(true)
    try {
      const body: ScheduleRequest = {
        name,
        suiteId: selectedSuiteId,
        environmentId: selectedEnvId,
        cron,
        timeZone,
        variables: Object.fromEntries(
          variables.filter((v) => v.name.trim() !== '').map((v) => [v.name.trim(), v.value]),
        ),
        enabled,
      }
      if (editingId === null) {
        await createSchedule(projectId, body)
      } else {
        await updateSchedule(projectId, editingId, body)
      }
      closeForm()
      await refresh()
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    } finally {
      setSaving(false)
    }
  }

  // Aç/kapat: aynı kaydı yalnızca enabled değişmiş olarak geri gönderiyoruz (PUT tüm alanları ister).
  async function toggle(schedule: Schedule) {
    try {
      await updateSchedule(projectId, schedule.id, {
        name: schedule.name,
        suiteId: schedule.suiteId,
        environmentId: schedule.environmentId,
        cron: schedule.cron,
        timeZone: schedule.timeZone,
        variables: schedule.variables,
        enabled: !schedule.enabled,
      })
      await refresh()
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  async function handleDelete(schedule: Schedule) {
    if (!confirm(`"${schedule.name}" zamanlaması silinsin mi?`)) return
    try {
      await deleteSchedule(projectId, schedule.id)
      if (editingId === schedule.id) closeForm()
      await refresh()
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  async function showLastRun(runId: number) {
    try {
      const run = await getRun(projectId, runId)
      if (run.kind === 'SUITE') setShown(run.result)
      setError(null)
    } catch (e) {
      // 404: kayıt saklama süresi dolduğu için silinmiş olabilir.
      setError(errorMessage(e))
    }
  }

  const canCreate = suites.length > 0 && environments.length > 0

  return (
    <div className="card mt-6 border-0">
      <div className="card-body p-5">
        <div className="mb-4 flex items-center justify-between gap-2">
          <h2 className="card-title text-lg">Zamanlamalar</h2>
          <div className="flex gap-2">
            <button
              className="btn btn-outline-neutral btn-sm inline-flex items-center gap-1"
              onClick={handleRefresh}
              disabled={refreshing}
              title="Son durumları yeniden yükle"
            >
              <RefreshCw size={14} /> Yenile
            </button>
            {!formOpen && canCreate && (
              <button className="btn btn-outline-primary btn-sm inline-flex items-center gap-1" onClick={openNew}>
                <Plus size={14} /> Yeni zamanlama
              </button>
            )}
          </div>
        </div>

        {error && <div className="alert alert-subtle-danger mb-4" role="alert">{error}</div>}

        {formOpen && (
          <form onSubmit={handleSubmit} className="mb-6 rounded-md border border-subtle p-4">
            <div className="mb-4 grid gap-4 sm:grid-cols-3">
              <div className="form-field">
                <label htmlFor="scheduleName" className="form-label">Zamanlama adı</label>
                <input
                  id="scheduleName"
                  className="form-control"
                  value={name}
                  onChange={(e) => setName(e.target.value)}
                  placeholder="Gece regresyonu"
                  maxLength={200}
                  required
                />
              </div>
              <div className="form-field">
                <label htmlFor="scheduleSuite" className="form-label">Takım</label>
                <select
                  id="scheduleSuite"
                  className="form-select"
                  value={selectedSuiteId ?? ''}
                  onChange={(e) => setSuiteId(Number(e.target.value))}
                >
                  {suites.map((s) => (
                    <option key={s.id} value={s.id}>{s.name} ({s.testCases.length} test)</option>
                  ))}
                </select>
              </div>
              <div className="form-field">
                <label htmlFor="scheduleEnv" className="form-label">Ortam</label>
                <select
                  id="scheduleEnv"
                  className="form-select"
                  value={selectedEnvId ?? ''}
                  onChange={(e) => setEnvironmentId(Number(e.target.value))}
                >
                  {environments.map((env) => (
                    <option key={env.id} value={env.id}>{env.name}</option>
                  ))}
                </select>
              </div>
            </div>

            <div className="mb-4 grid gap-4 xl:grid-cols-2">
              <div>
                {/* flex-wrap: yer yetmezse saat dilimi alta iner; cron kutusu en az 14rem kalır. */}
                <div className="mb-3 flex flex-wrap gap-4">
                  <div className="form-field min-w-56 flex-1">
                    <label htmlFor="scheduleCron" className="form-label">Ne zaman (cron)</label>
                    <input
                      id="scheduleCron"
                      className="form-control font-mono"
                      value={cron}
                      onChange={(e) => setCron(e.target.value)}
                      maxLength={100}
                      required
                      aria-describedby="scheduleCronHelp"
                    />
                    <div id="scheduleCronHelp" className="mt-1 text-xs text-muted">
                      saniye dakika saat gün ay haftanın-günü · 5 alanlı (saniyesiz) yazım da olur
                    </div>
                  </div>
                  <div className="form-field w-48">
                    <label htmlFor="scheduleZone" className="form-label">Saat dilimi</label>
                    <select
                      id="scheduleZone"
                      className="form-select"
                      value={timeZone}
                      onChange={(e) => setTimeZone(e.target.value)}
                    >
                      {zoneOptions.map((z) => (
                        <option key={z} value={z}>{z}</option>
                      ))}
                    </select>
                  </div>
                </div>
                <div className="flex flex-wrap gap-1">
                  {presets.map((p) => (
                    <button
                      key={p.cron}
                      type="button"
                      className={`btn btn-sm ${cron === p.cron ? 'btn-subtle-primary' : 'btn-outline-neutral'}`}
                      onClick={() => setCron(p.cron)}
                    >
                      {p.label}
                    </button>
                  ))}
                </div>
              </div>

              {/* aria-live: içerik değişince ekran okuyucu yeni metni okur (önizleme kendiliğinden güncelleniyor). */}
              <div className="rounded-md bg-subtle p-3" aria-live="polite">
                <div className="mb-2 flex items-center gap-1 text-sm font-semibold">
                  <CalendarClock size={14} /> Sonraki çalışmalar
                </div>
                {previewError ? (
                  <p className="mb-0 text-sm text-danger">{previewError}</p>
                ) : preview === null ? (
                  <p className="mb-0 text-sm text-muted">Hesaplanıyor…</p>
                ) : (
                  <ol className="mb-0 list-none ps-0 text-sm">
                    {preview.nextRuns.map((run) => (
                      <li key={run}>{formatTime(run, preview.timeZone)}</li>
                    ))}
                  </ol>
                )}
              </div>
            </div>

            <div className="mb-4">
              <span className="form-label">Değişkenler (her çalıştırmada takıma verilir; sır yazmayın)</span>
              <KeyValueEditor rows={variables} onChange={setVariables} namePlaceholder="ad" valuePlaceholder="değer" />
            </div>

            <div className="form-check mb-4">
              <input
                id="scheduleEnabled"
                type="checkbox"
                className="form-check-input"
                checked={enabled}
                onChange={(e) => setEnabled(e.target.checked)}
              />
              <label htmlFor="scheduleEnabled" className="form-check-label">Açık (kapalıyken hiç çalışmaz)</label>
            </div>

            <div className="flex gap-2">
              <button type="submit" className="btn btn-primary" disabled={saving || previewError !== null}>
                {saving ? 'Kaydediliyor…' : editingId === null ? 'Zamanlamayı kaydet' : 'Kaydet'}
              </button>
              <button type="button" className="btn btn-outline-neutral" onClick={closeForm}>Vazgeç</button>
            </div>
          </form>
        )}

        {schedules.length === 0 ? (
          !formOpen && (
            <p className="mb-0 text-muted">
              {canCreate
                ? 'Henüz zamanlama yok. Bir takımı belirli saatlerde otomatik çalıştırmak için "Yeni zamanlama"ya basın.'
                : 'Zamanlama oluşturmak için önce bir ortam ve bir test takımı gerekli.'}
            </p>
          )
        ) : (
          <div className="overflow-x-auto">
            <table className="table">
              <thead>
                <tr>
                  <th scope="col" className="ps-0">Ad</th>
                  <th scope="col">Takım · ortam</th>
                  <th scope="col">Sonraki çalışma</th>
                  <th scope="col">Son çalışma</th>
                  <th scope="col"></th>
                </tr>
              </thead>
              <tbody>
                {schedules.map((schedule) => {
                  const status = schedule.lastStatus === null ? null : statusLabels[schedule.lastStatus]
                  return (
                    <tr key={schedule.id} className={schedule.id === editingId ? 'table-active' : undefined}>
                      <td className="ps-0">
                        <div className="font-semibold">{schedule.name}</div>
                        <div className="text-sm text-muted">
                          <code className="whitespace-nowrap">{schedule.cron}</code> · {schedule.timeZone}
                        </div>
                      </td>
                      <td className="text-sm">
                        {schedule.suiteName} · <span className="font-semibold">{schedule.environmentName}</span>
                      </td>
                      <td className="whitespace-nowrap text-sm">
                        {schedule.enabled ? (
                          formatTime(schedule.nextRunAt)
                        ) : (
                          <span className="badge badge-subtle-neutral">kapalı</span>
                        )}
                      </td>
                      <td className="text-sm">
                        {status === null ? (
                          <span className="text-muted">Henüz çalışmadı</span>
                        ) : (
                          <>
                            {schedule.lastRunId !== null ? (
                              <button
                                type="button"
                                className={`badge ${status.badge}`}
                                onClick={() => showLastRun(schedule.lastRunId!)}
                                title="Sonucu göster"
                              >
                                {status.text}
                              </button>
                            ) : (
                              <span className={`badge ${status.badge}`}>{status.text}</span>
                            )}
                            <span className="ms-2 whitespace-nowrap text-muted">{formatTime(schedule.lastRunAt)}</span>
                            {schedule.lastMessage && <div className="text-muted">{schedule.lastMessage}</div>}
                          </>
                        )}
                      </td>
                      <td className="pe-0 text-end whitespace-nowrap">
                        <button className="btn btn-text-primary btn-sm" onClick={() => toggle(schedule)}>
                          {schedule.enabled ? 'Kapat' : 'Aç'}
                        </button>
                        <button className="btn btn-text-primary btn-sm" onClick={() => startEdit(schedule)}>
                          Düzenle
                        </button>
                        <button className="btn btn-text-danger btn-sm" onClick={() => handleDelete(schedule)}>
                          Sil
                        </button>
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
        )}

        {shown && <SuiteRunResult key={`${shown.suiteId}-${shown.startedAt}`} result={shown} projectId={projectId} />}
      </div>
    </div>
  )
}
