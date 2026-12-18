import { useCallback, useEffect, useRef, useState } from 'react'
import { errorMessage } from '../../api/client'
import type { TargetStatus } from '../../api/dashboard'
import type { Environment } from '../../api/environments'
import { cancelRun, missingResultMessage, waitForRun } from '../../api/runs'
import { runCounts, startScenario, type EnvironmentMap, type Scenario, type ScenarioRunResponse } from '../../api/scenarios'
import { startTestSuite, type SuiteRunResponse, type TestSuite } from '../../api/testSuites'
import { missingInputs } from '../runVariables'

// Dashboard'daki "Tümünü çalıştır" ve satırdaki tek tek "Çalıştır" düğmelerinin ortak mantığı.
//
// Senaryolar ve test setleri SIRAYLA çalışır (biri bitmeden diğeri başlamaz): hedef API'leri aynı anda
// onlarca istekle yormamak ve iki senaryonun aynı test verisini aynı anda değiştirip birbirini bozmaması için.
// Her biri bittiği anda satırı güncellenir; kullanıcı ilerlemeyi canlı görür.
// Faz 6a: her biri arka planda başlatılır (202 + çalıştırma numarası) ve bitene kadar izlenir; böylece satırda
// "3/7 adım" ilerlemesi görünür ve "Durdur" süren çalıştırmayı da iptal edebilir.

// Bir satırın o anki canlı durumu. Bu durum yalnızca tarayıcıda; asıl kayıt yine çalıştırma geçmişine düşer.
export type LiveState =
  | { status: 'queued' }
  // progress: "3/7 adım"; ilk yanıt gelene kadar null.
  | { status: 'running'; progress: string | null }
  | { status: 'skipped'; reason: string }
  | { status: 'error'; message: string }
  | { status: 'done'; passed: boolean; passedCount: number; totalCount: number; durationMs: number;
      result: { kind: 'SCENARIO'; value: ScenarioRunResponse } | { kind: 'SUITE'; value: SuiteRunResponse } }

// Satırların anahtarı: "SCENARIO:12". Senaryo ve set id'leri ayrı sayaçlardan gelir, çakışabilir.
export function targetKey(target: Pick<TargetStatus, 'kind' | 'id'>): string {
  return `${target.kind}:${target.id}`
}

export type BatchSummary = { total: number; finished: number; passed: number; failed: number; skipped: number }

type Definitions = {
  scenarios: Scenario[]
  suites: TestSuite[]
  // API id'si → o API'nin ortamları
  environmentsByProject: Record<number, Environment[]>
}

// Çalıştırmadan önce: her API için seçilen ADDAKİ ortamı bul (DEV seçildiyse her API'nin "DEV" ortamı),
// eksik değişken var mı bak. Sorun varsa çalıştırmak yerine nedenini döner.
type Plan = { ok: true; environments: EnvironmentMap } | { ok: false; reason: string }

function plan(target: TargetStatus, environmentName: string, defs: Definitions): Plan {
  const definition = target.kind === 'SCENARIO'
    ? defs.scenarios.find((s) => s.id === target.id)
    : defs.suites.find((s) => s.id === target.id)
  if (!definition) return { ok: false, reason: 'Silinmiş ya da henüz yüklenmedi' }
  if (definition.projects.length === 0) return { ok: false, reason: 'İçinde test yok' }

  const environments: EnvironmentMap = {}
  for (const project of definition.projects) {
    const match = (defs.environmentsByProject[project.id] ?? []).find(
      (e) => e.name.toLocaleLowerCase('tr') === environmentName.toLocaleLowerCase('tr'),
    )
    if (!match) return { ok: false, reason: `${project.name} API'sinin ${environmentName} ortamı yok` }
    environments[project.id] = match.id
  }
  // Toplu çalıştırmada değişken sorulmaz: yalnızca kayıtlı varsayılanlarla çalışabilenler çalışır.
  const missing = missingInputs(definition, [])
  if (missing.length > 0) return { ok: false, reason: `Eksik değişken: ${missing.join(', ')}` }
  // Boş veri setiyle senaryo çalışamaz (backend de reddeder); atlayıp nedenini gösteriyoruz.
  if ('dataset' in definition && definition.dataset?.rowCount === 0) {
    return { ok: false, reason: `'${definition.dataset.name}' veri seti boş` }
  }
  return { ok: true, environments }
}

// Bir satırı çalıştırma çağrısının dışarıyla konuştuğu yerler.
type RunHooks = {
  // Çalıştırma başladı: numarası (Durdur'da iptal için).
  onStarted: (runId: number) => void
  // Süren çalıştırmanın ilerleme metni.
  onProgress: (text: string) => void
  // Dashboard'dan çıkılınca durumu sormayı bırakmak için.
  signal: AbortSignal
}

async function runOne(target: TargetStatus, environments: EnvironmentMap, hooks: RunHooks): Promise<LiveState> {
  const started = target.kind === 'SCENARIO'
    ? await startScenario(target.id, environments, {})
    : await startTestSuite(target.id, environments, {})
  hooks.onStarted(started.runId)
  const detail = await waitForRun(started.runId, (summary) => {
    const p = summary.progress
    if (p) hooks.onProgress(p.cancelRequested ? 'İptal ediliyor…' : `${p.done}/${p.total} ${p.unit}`)
  }, hooks.signal)
  // Sonucu yoksa (yarıda kaldı) hata olarak gösterilir.
  if (detail.result === null) return { status: 'error', message: missingResultMessage(detail.summary) }
  if (detail.kind === 'SCENARIO') {
    const r: ScenarioRunResponse = { ...detail.result, runId: detail.summary.id }
    // Veri setli senaryoda sayılar iterasyon (geçmişteki kayıtla aynı), değilse adım.
    const counts = runCounts(r)
    return { status: 'done', passed: r.passed, passedCount: counts.passed, totalCount: counts.total,
      durationMs: r.durationMs, result: { kind: 'SCENARIO', value: r } }
  }
  if (detail.kind !== 'SUITE') return { status: 'error', message: 'Beklenmeyen çalıştırma türü' }
  const r: SuiteRunResponse = { ...detail.result, runId: detail.summary.id }
  return { status: 'done', passed: r.passed, passedCount: r.passedTests, totalCount: r.totalTests,
    durationMs: r.durationMs, result: { kind: 'SUITE', value: r } }
}

export function useBatchRun(defs: Definitions, onFinished: () => void) {
  const [live, setLive] = useState<Record<string, LiveState>>({})
  const [running, setRunning] = useState(false)
  const [summary, setSummary] = useState<BatchSummary | null>(null)
  // useRef: değeri değişince ekran yeniden çizilmeyen kutu. Döngü her turda "durdur dendi mi?" diye buna bakar.
  const stopRequested = useRef(false)
  // Şu an süren çalıştırmanın numarası: Durdur ona iptal isteği gönderir.
  const currentRunId = useRef<number | null>(null)
  // Dashboard kapanınca izlemeyi bırak (çalıştırmalar sunucuda biter, geçmişe düşer).
  const abort = useRef(new AbortController())
  useEffect(() => {
    const controller = new AbortController()
    abort.current = controller
    return () => controller.abort()
  }, [])

  const run = useCallback(async (targets: TargetStatus[], environmentName: string) => {
    stopRequested.current = false
    setRunning(true)
    const counts: BatchSummary = { total: targets.length, finished: 0, passed: 0, failed: 0, skipped: 0 }
    setSummary({ ...counts })
    // Hepsi önce "sırada"; önceki toplu çalıştırmanın satır durumları silinir.
    setLive(Object.fromEntries(targets.map((t) => [targetKey(t), { status: 'queued' } as LiveState])))

    for (const target of targets) {
      const key = targetKey(target)
      if (stopRequested.current) {
        setLive((prev) => ({ ...prev, [key]: { status: 'skipped', reason: 'Durduruldu' } }))
        counts.skipped++
        continue
      }
      const p = plan(target, environmentName, defs)
      let state: LiveState
      if (!p.ok) {
        state = { status: 'skipped', reason: p.reason }
        counts.skipped++
      } else {
        setLive((prev) => ({ ...prev, [key]: { status: 'running', progress: null } }))
        try {
          state = await runOne(target, p.environments, {
            onStarted: (runId) => {
              currentRunId.current = runId
              // Durdur, başlatma isteği sürerken basıldıysa: başlar başlamaz iptal et.
              if (stopRequested.current) void cancelRun(runId).catch(() => {})
            },
            onProgress: (text) => setLive((prev) => ({ ...prev, [key]: { status: 'running', progress: text } })),
            signal: abort.current.signal,
          })
          if (state.status === 'done' && state.passed) counts.passed++
          else counts.failed++
        } catch (e) {
          // Sayfadan çıkıldı: kalan satırlarla uğraşma (ekran zaten yok).
          if (e instanceof DOMException && e.name === 'AbortError') return
          // Ör. aynı anda çalıştırma sınırı (429) ya da süre sınırı: kalan sayılır, sıradakiyle devam edilir.
          state = { status: 'error', message: errorMessage(e) }
          counts.failed++
        } finally {
          currentRunId.current = null
        }
      }
      counts.finished++
      setLive((prev) => ({ ...prev, [key]: state }))
      setSummary({ ...counts })
    }
    setRunning(false)
    onFinished()
  }, [defs, onFinished])

  // Sıradakiler çalıştırılmaz; süren çalıştırma da iptal edilir (sürmekte olan HTTP isteği bitince durur).
  const stop = useCallback(() => {
    stopRequested.current = true
    const runId = currentRunId.current
    // Bu arada bittiyse sunucu 409 der; önemli değil.
    if (runId !== null) void cancelRun(runId).catch(() => {})
  }, [])

  const clear = useCallback(() => {
    setSummary(null)
    setLive({})
  }, [])

  return { live, running, summary, run, stop, clear }
}
