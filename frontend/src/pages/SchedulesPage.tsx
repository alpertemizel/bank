import { CalendarClock, Plus, RefreshCw } from 'lucide-react'
import { useEffect, useState, type FormEvent } from 'react'
import { errorMessage } from '../api/client'
import { environmentsLabel } from '../api/environments'
import type { NameValue } from '../api/explorer'
import { getRun, missingResultMessage } from '../api/runs'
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
import { listScenarios, type EnvironmentMap, type Scenario, type ScenarioRunResponse } from '../api/scenarios'
import { listTestSuites, type SuiteRunResponse, type TestSuite } from '../api/testSuites'
import EnvironmentMapPicker, { resolveEnvironments } from '../components/EnvironmentMapPicker'
import KeyValueEditor from '../components/KeyValueEditor'
import ScenarioRunResult from '../components/ScenarioRunResult'
import SuiteRunResult from '../components/SuiteRunResult'
import { useWorkspace } from '../components/useWorkspace'
import { missingInputs, toRecord } from '../components/runVariables'
import { useSession } from '../session/useSession'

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

// Zamanlamanın çalıştırdığı şey: bağımsız testlerden oluşan bir takım ya da adımları birbirine değişken
// aktaran bir senaryo (ör. Pet oluştur → sat → sil).
type TargetKind = 'SUITE' | 'SCENARIO'

// Son çalışmanın ayrıntısı: takım ya da senaryo sonucu. kind'a bakınca result'ın tipi belli olur.
type ShownRun = { kind: 'SUITE'; result: SuiteRunResponse } | { kind: 'SCENARIO'; result: ScenarioRunResponse }

// "/schedules": zamanlanmış çalıştırma. Bir test setini ya da senaryoyu cron ifadesine göre otomatik çalıştırır
// (ör. "Gece regresyonu her gece 02:00'de"). Her proje için hangi ortamda çalışacağı zamanlamada
// saklanır: Auth → DEV, PayHub → TEST. Sonuçlar normal çalıştırmalar gibi geçmişe düşer.
// Zamanlayıcı backend'de çalışır; bu ekran yalnızca zamanlamaları yönetir ve son durumlarını gösterir.
export default function SchedulesPage() {
  const workspace = useWorkspace()
  const { canAll } = useSession()
  const [schedules, setSchedules] = useState<Schedule[]>([])
  // Yalnızca zamanlanabilecekler: içindeki her API'de düzenleme yetkisi olan setler ve senaryolar.
  const [allSuites, setSuites] = useState<TestSuite[]>([])
  const [allScenarios, setScenarios] = useState<Scenario[]>([])
  const suites = allSuites.filter((s) => canAll('EDIT', s.projects.map((p) => p.id)))
  const scenarios = allScenarios.filter((s) => canAll('EDIT', s.projects.map((p) => p.id)))
  const [error, setError] = useState<string | null>(null)
  const [refreshing, setRefreshing] = useState(false)

  // Form
  const [formOpen, setFormOpen] = useState(false)
  const [editingId, setEditingId] = useState<number | null>(null)
  const [name, setName] = useState('')
  const [targetKind, setTargetKind] = useState<TargetKind>('SUITE')
  const [suiteId, setSuiteId] = useState<number | null>(null)
  const [scenarioId, setScenarioId] = useState<number | null>(null)
  const [environments, setEnvironments] = useState<EnvironmentMap>({})
  const [cron, setCron] = useState(presets[0].cron)
  const [timeZone, setTimeZone] = useState(browserTimeZone)
  const [variables, setVariables] = useState<NameValue[]>([])
  const [enabled, setEnabled] = useState(true)
  const [saving, setSaving] = useState(false)

  // Cron önizlemesi: ya sonraki çalışma zamanları ya da ifadenin neden geçersiz olduğu.
  const [preview, setPreview] = useState<CronPreview | null>(null)
  const [previewError, setPreviewError] = useState<string | null>(null)

  // Son çalışmanın ayrıntısı (geçmişten okunur).
  const [shown, setShown] = useState<ShownRun | null>(null)

  const selectedSuite = suites.find((s) => s.id === suiteId) ?? suites[0] ?? null
  const selectedScenario = scenarios.find((s) => s.id === scenarioId) ?? scenarios[0] ?? null
  // Seçili hedef. Takım ve senaryo burada kullandığımız alanlarda (projects, defaultVariables, inputVariables)
  // aynı biçimde; bu yüzden formun geri kalanı hangisi olduğunu bilmek zorunda değil.
  const target = targetKind === 'SUITE' ? selectedSuite : selectedScenario
  // Türkçe ekler kelimeye göre değiştiği için (test setine / senaryoya) her biçimi ayrı yazıyoruz.
  const words = targetKind === 'SUITE'
    ? { base: 'test seti', in: 'test setindeki', to: 'test setine', of: 'test setinin' }
    : { base: 'senaryo', in: 'senaryodaki', to: 'senaryoya', of: 'senaryonun' }
  // Her proje için ortam (seçilmediyse projenin ilk ortamı); ortamı olmayan proje varsa null.
  const chosenEnvironments = target === null ? null : resolveEnvironments(target.projects, workspace, environments)
  const zoneOptions = timeZones.includes(timeZone) ? timeZones : [timeZone, ...timeZones]
  // Hedefin istediği ama ne burada ne varsayılanlarında değeri olan değişkenler. Backend de kaydı 400 ile
  // reddeder: zamanlama gece çalışıp hata almasın diye eksik baştan söylenir.
  const missingVariables = target === null ? [] : missingInputs(target, variables)
  const targetDefaults = target === null ? [] : Object.keys(target.defaultVariables)

  // Listeler birbirinden bağımsız; aynı anda iste (bkz. ProjectDetailPage'deki Promise.all açıklaması).
  function loadAll() {
    return Promise.all([listSchedules(), listTestSuites(), listScenarios()])
  }

  async function refresh() {
    const [loadedSchedules, loadedSuites, loadedScenarios] = await loadAll()
    setSchedules(loadedSchedules)
    setSuites(loadedSuites)
    setScenarios(loadedScenarios)
  }

  useEffect(() => {
    loadAll()
      .then(([loadedSchedules, loadedSuites, loadedScenarios]) => {
        setSchedules(loadedSchedules)
        setSuites(loadedSuites)
        setScenarios(loadedScenarios)
      })
      .catch((e) => setError(errorMessage(e)))
  }, [])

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
    // Takım yoksa senaryo ile başla (yalnızca senaryosu olan biri de zamanlama kurabilsin).
    setTargetKind(suites.length === 0 && scenarios.length > 0 ? 'SCENARIO' : 'SUITE')
    setSuiteId(null)
    setScenarioId(null)
    setEnvironments({})
    setCron(presets[0].cron)
    setTimeZone(browserTimeZone)
    setVariables([])
    setEnabled(true)
    setFormOpen(true)
    setError(null)
    // Listeler bu sayfa açıldıktan sonra değişmiş olabilir (yeni takım/senaryo eklendi).
    void listTestSuites().then(setSuites).catch(() => {})
    void listScenarios().then(setScenarios).catch(() => {})
  }

  function startEdit(schedule: Schedule) {
    setEditingId(schedule.id)
    setName(schedule.name)
    setTargetKind(schedule.scenarioId !== null ? 'SCENARIO' : 'SUITE')
    setSuiteId(schedule.suiteId)
    setScenarioId(schedule.scenarioId)
    setEnvironments(toMap(schedule))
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
    if (target === null || chosenEnvironments === null) return
    setSaving(true)
    try {
      const body: ScheduleRequest = {
        name,
        suiteId: targetKind === 'SUITE' ? target.id : null,
        scenarioId: targetKind === 'SCENARIO' ? target.id : null,
        environments: chosenEnvironments,
        cron,
        timeZone,
        variables: toRecord(variables),
        enabled,
      }
      if (editingId === null) {
        await createSchedule(body)
      } else {
        await updateSchedule(editingId, body)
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
      await updateSchedule(schedule.id, {
        name: schedule.name,
        suiteId: schedule.suiteId,
        scenarioId: schedule.scenarioId,
        environments: toMap(schedule),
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
      await deleteSchedule(schedule.id)
      if (editingId === schedule.id) closeForm()
      await refresh()
      setError(null)
    } catch (e) {
      setError(errorMessage(e))
    }
  }

  async function showLastRun(runId: number) {
    try {
      const run = await getRun(runId)
      // Sürüyorsa ya da yarıda kaldıysa sonuç yok (Faz 6a): nedenini göster.
      if (run.result === null) {
        setError(missingResultMessage(run.summary))
        return
      }
      if (run.kind === 'SUITE') setShown({ kind: 'SUITE', result: run.result })
      if (run.kind === 'SCENARIO') setShown({ kind: 'SCENARIO', result: run.result })
      setError(null)
    } catch (e) {
      // 404: kayıt saklama süresi dolduğu için silinmiş olabilir.
      setError(errorMessage(e))
    }
  }

  const canCreate = suites.length > 0 || scenarios.length > 0

  return (
    <>
      <h1 className="mb-1 text-2xl font-bold">Zamanlama</h1>
      <p className="text-muted">
        Test setlerini ya da senaryoları belirli saatlerde otomatik çalıştırın. Sonuçlar çalıştırma geçmişine düşer.
      </p>
      {workspace.error && <div className="alert alert-subtle-danger mt-4" role="alert">{workspace.error}</div>}
      <div className="card mt-6 border-0">
        <div className="card-body p-5">
          <div className="mb-4 flex items-center justify-between gap-2">
            <h2 className="card-title text-lg">Tüm zamanlamalar</h2>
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
              <div className="mb-4 grid gap-4 sm:grid-cols-2">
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
                  {/* Önce ne çalışacağı (takım/senaryo), sonra hangisi. Tür değişince ortam seçimi sıfırlanır:
                      yeni hedefin projeleri farklı olabilir. */}
                  <div className="mb-1 flex items-center gap-4">
                    <span className="form-label mb-0">Çalıştırılacak</span>
                    {(['SUITE', 'SCENARIO'] as const).map((kind) => (
                      <label key={kind} className="inline-flex items-center gap-1 text-sm">
                        <input
                          type="radio"
                          name="scheduleTargetKind"
                          className="form-check-input"
                          checked={targetKind === kind}
                          onChange={() => {
                            setTargetKind(kind)
                            setEnvironments({})
                          }}
                        />
                        {kind === 'SUITE' ? 'Test seti' : 'Senaryo'}
                      </label>
                    ))}
                  </div>
                  {targetKind === 'SUITE' ? (
                    <select
                      id="scheduleTarget"
                      aria-label="Test seti"
                      className="form-select"
                      value={selectedSuite?.id ?? ''}
                      onChange={(e) => setSuiteId(Number(e.target.value))}
                    >
                      {suites.map((s) => (
                        <option key={s.id} value={s.id}>{s.name} ({s.testCases.length} test)</option>
                      ))}
                    </select>
                  ) : (
                    <select
                      id="scheduleTarget"
                      aria-label="Senaryo"
                      className="form-select"
                      value={selectedScenario?.id ?? ''}
                      onChange={(e) => setScenarioId(Number(e.target.value))}
                    >
                      {scenarios.map((s) => (
                        <option key={s.id} value={s.id}>{s.name} ({s.steps.length} adım)</option>
                      ))}
                    </select>
                  )}
                  {target === null && (
                    <p className="mt-1 mb-0 text-sm text-muted">
                      Henüz {words.base} yok; önce Test tanımları menüsünden bir {words.base} oluşturun.
                    </p>
                  )}
                  <p className="mt-1 mb-0 text-xs text-muted">
                    {targetKind === 'SUITE'
                      ? 'Test seti: testler bağımsız çalışır, biri kalsa da diğerleri devam eder.'
                      : 'Senaryo: adımlar sırayla çalışır, bir adımın çektiği değişken sonrakine geçer; bir adım kalınca durur.'}
                  </p>
                </div>
              </div>

              {target && (
                <div className="mb-4">
                  <span className="form-label">Ortamlar ({words.in} her API için)</span>
                  <EnvironmentMapPicker
                    projects={target.projects}
                    workspace={workspace}
                    value={environments}
                    onChange={setEnvironments}
                    idPrefix="scheduleEnv"
                  />
                  {chosenEnvironments === null && !workspace.loading && (
                    <p className="mt-2 mb-0 text-sm text-danger">Ortamı olmayan API var; önce o API'ye ortam ekleyin.</p>
                  )}
                </div>
              )}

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
                <span className="form-label">Değişkenler (her çalıştırmada {words.to} verilir; sır yazmayın)</span>
                {targetDefaults.length > 0 && (
                  <p className="mb-2 text-sm text-muted">
                    Girilmeyenler için {words.of} varsayılanları kullanılır:{' '}
                    {targetDefaults.map((n, i) => <span key={n}>{i > 0 && ', '}<code>{n}</code></span>)}.
                  </p>
                )}
                <KeyValueEditor rows={variables} onChange={setVariables} namePlaceholder="ad" valuePlaceholder="değer" />
                {missingVariables.length > 0 && (
                  <div className="mt-2 flex flex-wrap items-center gap-2 text-sm text-danger">
                    <span>Eksik değişken: {missingVariables.join(', ')}.</span>
                    {/* Eksikler için adı yazılı boş satır ekler; kullanıcı yalnızca değeri yazar. */}
                    <button
                      type="button"
                      className="btn btn-text-primary btn-sm"
                      onClick={() => setVariables([
                        ...variables.filter((v) => !missingVariables.includes(v.name.trim())),
                        ...missingVariables.map((n) => ({ name: n, value: '' })),
                      ])}
                    >
                      Satır ekle
                    </button>
                  </div>
                )}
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
                <button type="submit" className="btn btn-primary" disabled={saving || target === null || previewError !== null || chosenEnvironments === null || missingVariables.length > 0}>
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
                  ? 'Henüz zamanlama yok. Bir test setini ya da senaryoyu belirli saatlerde otomatik çalıştırmak için "Yeni zamanlama"ya basın.'
                  : 'Zamanlama oluşturmak için düzenleyebildiğiniz bir test seti ya da senaryo gerekli (Test tanımları menüsü).'}
              </p>
            )
          ) : (
            <div className="overflow-x-auto">
              <table className="table">
                <thead>
                  <tr>
                    <th scope="col" className="ps-0">Ad</th>
                    <th scope="col">Çalıştırılan · ortamlar</th>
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
                          <span className="badge badge-subtle-neutral me-1">
                            {schedule.scenarioId !== null ? 'Senaryo' : 'Test seti'}
                          </span>
                          {schedule.scenarioName ?? schedule.suiteName} ·{' '}
                          <span className="font-semibold">{environmentsLabel(schedule.environments)}</span>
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
                          {canAll('EDIT', schedule.environments.map((e) => e.projectId)) && <><button className="btn btn-text-primary btn-sm" onClick={() => toggle(schedule)}>
                            {schedule.enabled ? 'Kapat' : 'Aç'}
                          </button>
                          <button className="btn btn-text-primary btn-sm" onClick={() => startEdit(schedule)}>
                            Düzenle
                          </button>
                          <button className="btn btn-text-danger btn-sm" onClick={() => handleDelete(schedule)}>
                            Sil
                          </button></>}
                        </td>
                      </tr>
                    )
                  })}
                </tbody>
              </table>
            </div>
          )}

          {shown?.kind === 'SUITE' && (
            <SuiteRunResult key={`${shown.result.suiteId}-${shown.result.startedAt}`} result={shown.result} />
          )}
          {shown?.kind === 'SCENARIO' && (
            <ScenarioRunResult key={`${shown.result.scenarioId}-${shown.result.startedAt}`} result={shown.result} />
          )}
        </div>
      </div>
    </>
  )
}

// Zamanlamanın kayıtlı ortamlarını istek biçimine çevirir: [{projectId: 3, environmentId: 7}] → {3: 7}.
function toMap(schedule: Schedule): EnvironmentMap {
  return Object.fromEntries(schedule.environments.map((e) => [e.projectId, e.environmentId]))
}
