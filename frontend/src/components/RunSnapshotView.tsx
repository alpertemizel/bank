import { CheckCircle2, Download, Eraser, GitBranch, RefreshCw, Timer, Variable } from 'lucide-react'
import { useEffect, useState, type ReactNode } from 'react'
import { errorMessage } from '../api/client'
import { columnTypeLabels } from '../api/datasets'
import {
  getRunSnapshot,
  type RunKind,
  type RunSnapshot,
  type RunSnapshotResponse,
  type ScenarioDefinition,
  type SnapshotStep,
  type SuiteDefinition,
} from '../api/runs'
import type { TestCase } from '../api/testCases'
import { assertionTypeLabels, operatorLabels } from './AssertionsEditor'
import { authTypeLabels } from './CredentialForm'
import { methodBadgeClass } from './methodBadge'
import { compareSnapshots, type ChangeKind, type SnapshotComparison } from './snapshotDiff'
import StepProject from './StepProject'

// Veri setinin ekranda gösterilen satır sayısı; tamamı "JSON indir" ile alınabilir.
const SHOWN_ROWS = 20

const kindNames: Record<RunKind, string> = { TEST: 'test', SCENARIO: 'senaryo', SUITE: 'test seti' }

const changeLabels: Record<ChangeKind, { text: string; badge: string }> = {
  added: { text: 'eklendi', badge: 'badge-subtle-success' },
  removed: { text: 'kaldırıldı', badge: 'badge-subtle-danger' },
  changed: { text: 'değişti', badge: 'badge-subtle-warning' },
}

// Geçmişteki bir çalıştırmanın "Çalıştırılan tanım" sekmesi (Faz 5a): çalıştırma anında kullanılan senaryo/test seti,
// testler, ortamlar, başlangıç değişkenleri ve veri seti. Bunlar sonradan değişse de burada o anki hali görünür.
// Aynı hedefin bir önceki çalıştırmasının kopyası da çekilir ve ikisi karşılaştırılır: "dün geçiyordu, bugün kalıyor;
// arada tanımda ne değişti?"
export default function RunSnapshotView({ runId, kind }: { runId: number; kind: RunKind }) {
  const [data, setData] = useState<RunSnapshotResponse | null>(null)
  const [comparison, setComparison] = useState<SnapshotComparison | null>(null)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    // ignore: bileşen kapandıktan sonra gelen yanıt state'e yazılmasın (bkz. RunHistoryPage).
    let ignore = false
    async function load() {
      try {
        const current = await getRunSnapshot(runId)
        if (ignore) return
        setData(current)
        if (current.snapshot && current.previousRunId !== null) {
          const previous = await getRunSnapshot(current.previousRunId)
          if (!ignore && previous.snapshot) {
            setComparison(compareSnapshots(kind, previous.snapshot, current.snapshot))
          }
        }
      } catch (e) {
        if (!ignore) setError(errorMessage(e))
      }
    }
    void load()
    return () => {
      ignore = true
    }
  }, [runId, kind])

  if (error) return <div className="alert alert-subtle-danger mt-4" role="alert">{error}</div>
  if (data === null) return <p className="mt-4 text-muted">Yükleniyor…</p>
  const snapshot = data.snapshot
  if (snapshot === null) {
    return (
      <p className="mt-4 text-muted">
        Bu çalıştırma, kullanılan tanımların saklanmaya başlamasından önce yapıldı; tanımın kopyası yok.
      </p>
    )
  }

  // Testler ilk geçtikleri sırayla: senaryoda adım sırası, test setinde çalışma sırası.
  const testOrder = orderedTests(kind, snapshot)

  return (
    <div className="mt-4">
      <div className="mb-4 flex flex-wrap items-start justify-between gap-3">
        <p className="mb-0 max-w-3xl text-sm text-muted">
          Bu çalıştırmada kullanılan tanımların değişmez kopyası. Test, {kindNames[kind]}, veri seti ya da ortam sonradan
          değişse de burada çalıştırma anındaki hali görünür. Sırların değeri saklanmaz.
        </p>
        <button
          type="button"
          className="btn btn-outline-neutral btn-sm inline-flex items-center gap-1"
          onClick={() => download(snapshot, runId)}
        >
          <Download size={14} aria-hidden /> JSON indir
        </button>
      </div>

      <PreviousComparison data={data} comparison={comparison} kind={kind} />

      {kind === 'SCENARIO' && snapshot.definition && (
        <Section title={`Senaryo: ${snapshot.definition.name}`}>
          <ScenarioSteps definition={snapshot.definition as ScenarioDefinition} snapshot={snapshot} />
        </Section>
      )}
      {kind === 'SUITE' && snapshot.definition && (
        <Section title={`Test seti: ${snapshot.definition.name}`}>
          <p className="mb-0 text-sm text-muted">
            {(snapshot.definition as SuiteDefinition).testCaseIds.length} test, aşağıdaki sırayla ve birbirinden
            bağımsız çalıştı.
          </p>
        </Section>
      )}

      <Section title={testOrder.length === 1 ? 'Test' : `Testler (${testOrder.length})`}>
        <div className="flex flex-col gap-2">
          {testOrder.map((test, i) => (
            <details key={test.id} className="rounded-md border border-subtle" open={testOrder.length === 1}>
              <summary className="flex cursor-pointer flex-wrap items-center gap-x-2 gap-y-1 px-3 py-2">
                {kind === 'SUITE' && <span className="w-6 text-sm text-muted">{i + 1}.</span>}
                <span className={`badge ${methodBadgeClass(test.method)}`}>{test.method}</span>
                <span className="font-semibold">{test.name}</span>
                <code className="text-sm text-muted">{test.path}</code>
                <StepProject name={snapshot.environments[test.projectId]?.projectName} />
              </summary>
              <div className="border-t border-subtle px-3 py-3">
                <TestDetail test={test} />
              </div>
            </details>
          ))}
        </div>
      </Section>

      <Section title="Ortamlar">
        <Environments snapshot={snapshot} />
      </Section>

      <Section title="Başlangıç değişkenleri">
        <StartVariables snapshot={snapshot} />
      </Section>

      {snapshot.dataset && (
        <Section title={`Veri seti: ${snapshot.dataset.name}`}>
          <Dataset snapshot={snapshot} />
        </Section>
      )}
    </div>
  )
}

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section className="mt-5">
      <h3 className="mb-2 text-base font-semibold">{title}</h3>
      {children}
    </section>
  )
}

// Önceki çalıştırmayla karşılaştırma: değişiklik yoksa tek satır, varsa nerede / hangi alan / önce / sonra tablosu.
function PreviousComparison({ data, comparison, kind }: {
  data: RunSnapshotResponse
  comparison: SnapshotComparison | null
  kind: RunKind
}) {
  if (data.previousRunId === null) {
    return (
      <p className="mb-0 text-sm text-muted">
        Bu {kindNames[kind]} için kopyası olan daha önceki bir çalıştırma yok; karşılaştırılacak bir şey yok.
      </p>
    )
  }
  const previous = `#${data.previousRunId}${data.previousStartedAt ? ` · ${new Date(data.previousStartedAt).toLocaleString('tr-TR')}` : ''}`
  if (comparison === null) {
    return <p className="mb-0 text-sm text-muted">Önceki çalıştırmayla ({previous}) karşılaştırılıyor…</p>
  }
  if (comparison.changes.length === 0) {
    return (
      <p className="mb-0 flex items-center gap-2 text-sm">
        <CheckCircle2 size={16} className="text-success" aria-hidden />
        Önceki çalıştırmadan ({previous}) bu yana tanımda değişiklik yok.
      </p>
    )
  }
  return (
    // .alert içini yan yana dizer (flex); başlık ve tablo alt alta dursun diye içerik tek bir kutuda.
    <div className="alert alert-subtle-warning mb-0">
      <div className="min-w-0 flex-1">
        <div className="mb-2 font-semibold">
          Önceki çalıştırmadan ({previous}) bu yana {comparison.changes.length}
          {comparison.truncated ? '+' : ''} değişiklik
        </div>
        <div className="overflow-x-auto">
          <table className="table table-sm mb-0 text-sm">
            <thead>
              <tr>
                <th scope="col" className="ps-0">Nerede</th>
                <th scope="col">Alan</th>
                <th scope="col"></th>
                <th scope="col">Önce</th>
                <th scope="col">Sonra</th>
              </tr>
            </thead>
            <tbody>
              {comparison.changes.map((c, i) => (
                <tr key={i}>
                  <td className="ps-0">{c.area}</td>
                  <td>{c.field}</td>
                  <td><span className={`badge ${changeLabels[c.kind].badge}`}>{changeLabels[c.kind].text}</span></td>
                  <td className="min-w-40 font-mono text-muted [overflow-wrap:anywhere]">{c.before}</td>
                  <td className="min-w-40 font-mono [overflow-wrap:anywhere]">{c.after}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {comparison.truncated && (
          <p className="mb-0 mt-2 text-xs">İlk {comparison.changes.length} değişiklik gösteriliyor.</p>
        )}
      </div>
    </div>
  )
}

// Senaryonun adımları; temizlik adımları ayrı başlığın altında (çalıştırma sonucundaki gibi).
function ScenarioSteps({ definition, snapshot }: { definition: ScenarioDefinition; snapshot: RunSnapshot }) {
  // Numara tüm listedeki sıra: temizlik adımları hep sonda, sonuç ekranındaki numaralarla aynı.
  const numbered = definition.steps.map((step, i) => ({ step, position: i + 1 }))
  const main = numbered.filter((s) => s.step.phase !== 'CLEANUP')
  const cleanup = numbered.filter((s) => s.step.phase === 'CLEANUP')
  const render = ({ step, position }: { step: SnapshotStep; position: number }) => (
    <li key={position} className="rounded-md border border-subtle px-3 py-2">
      <StepLine step={step} position={position} snapshot={snapshot} />
    </li>
  )
  return (
    <>
      {definition.description && <p className="mb-2 text-sm text-muted">{definition.description}</p>}
      <ol className="mb-0 flex list-none flex-col gap-2 ps-0">{main.map(render)}</ol>
      {cleanup.length > 0 && (
        <>
          <div className="mb-2 mt-3 flex items-center gap-2 text-sm">
            <Eraser size={14} className="text-muted" aria-hidden />
            <span className="font-semibold">Temizlik</span>
          </div>
          <ol className="mb-0 flex list-none flex-col gap-2 ps-0">{cleanup.map(render)}</ol>
        </>
      )}
    </>
  )
}

function StepLine({ step, position, snapshot }: { step: SnapshotStep; position: number; snapshot: RunSnapshot }) {
  const test = step.testCaseId === null ? undefined : snapshot.testCases[step.testCaseId]
  const name = step.name ?? test?.name ?? stepTypeNames[step.type]
  return (
    <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-sm">
      <span className="w-6 text-muted">{position}.</span>
      <code className="text-muted">{step.stepKey}</code>
      <StepIcon step={step} />
      {test && <StepProject name={snapshot.environments[test.projectId]?.projectName} />}
      <span className="font-semibold">{name}</span>
      {test && (
        <span className="inline-flex items-center gap-2">
          <span className={`badge ${methodBadgeClass(test.method)}`}>{test.method}</span>
          <code>{test.path}</code>
        </span>
      )}
      {step.type === 'DELAY' && <span className="text-muted">{step.delayMs} ms bekle</span>}
      {step.type === 'POLL' && (
        <span className="text-muted">
          bitiş koşulu <code>{step.untilCondition}</code> · her {seconds(step.pollIntervalMs)} sn, en fazla{' '}
          {seconds(step.pollTimeoutMs)} sn
        </span>
      )}
      {step.type === 'SET_VARIABLE' && (
        <span className="flex flex-wrap gap-x-3 font-mono text-muted">
          {(step.assignments ?? []).map((a) => <span key={a.name}>{a.name} = {a.formula}</span>)}
        </span>
      )}
      {step.condition && (
        <span className="ms-9 basis-full font-mono text-xs text-muted">
          <GitBranch size={12} className="me-1 inline" aria-label="Koşul" />
          {step.condition}
        </span>
      )}
      {(step.inputs ?? []).length > 0 && (
        <span className="ms-9 flex basis-full flex-wrap gap-x-3 font-mono text-xs text-muted">
          {(step.inputs ?? []).map((i) => <span key={i.name}>{`{{${i.name}}}`} ← {i.value}</span>)}
        </span>
      )}
    </div>
  )
}

const stepTypeNames: Record<SnapshotStep['type'], string> = {
  REQUEST: 'Test',
  DELAY: 'Bekle',
  SET_VARIABLE: 'Değişken ata',
  POLL: 'Sorgula',
}

function StepIcon({ step }: { step: SnapshotStep }) {
  if (step.type === 'DELAY') return <Timer size={14} className="text-muted" aria-label="Bekleme adımı" />
  if (step.type === 'POLL') return <RefreshCw size={14} className="text-muted" aria-label="Sorgula adımı" />
  if (step.type === 'SET_VARIABLE') return <Variable size={14} className="text-muted" aria-label="Değişken atama adımı" />
  return null
}

function seconds(ms: number | null): string {
  return ms === null ? '?' : String(ms / 1000)
}

// Bir testin istek, doğrulama, değişken çekme ve ayarları; boş bölümler gösterilmez.
function TestDetail({ test }: { test: TestCase }) {
  const pathParams = Object.entries(test.pathParams)
  return (
    <dl className="mb-0 grid grid-cols-1 gap-x-4 gap-y-2 text-sm sm:grid-cols-[12rem_1fr]">
      {test.description && <Row label="Açıklama">{test.description}</Row>}
      {pathParams.length > 0 && (
        <Row label="Yol parametreleri">
          <NameValues items={pathParams.map(([name, value]) => ({ name, value }))} separator=" = " />
        </Row>
      )}
      {test.queryParams.length > 0 && (
        <Row label="Sorgu parametreleri"><NameValues items={test.queryParams} separator=" = " /></Row>
      )}
      {test.headers.length > 0 && <Row label="Başlıklar"><NameValues items={test.headers} separator=": " /></Row>}
      {test.body && (
        <Row label="Gövde">
          <pre className="mb-0 max-h-64 overflow-auto rounded bg-subtle p-2 text-xs">{test.body}</pre>
        </Row>
      )}
      <Row label="Doğrulamalar">
        {test.assertions.length === 0 ? (
          <span className="text-muted">Yok</span>
        ) : (
          <ul className="mb-0 list-none ps-0">
            {test.assertions.map((a, i) => (
              <li key={i} className="font-mono">
                {assertionTypeLabels[a.type]}
                {a.target && <> <span className="text-muted">{a.target}</span></>} {operatorLabels[a.operator]}
                {a.expected !== null && <> {a.formula && <span title="Formül">ƒx </span>}{a.expected}</>}
              </li>
            ))}
          </ul>
        )}
      </Row>
      {test.extractions.length > 0 && (
        <Row label="Çekilen değişkenler">
          <ul className="mb-0 list-none ps-0">
            {test.extractions.map((e) => (
              <li key={e.variable} className="font-mono">
                {e.variable} ← <span className="text-muted">{e.source === 'HEADER' ? 'başlık' : 'JSON'}</span> {e.expression}
                {e.optional && <span className="text-muted"> (isteğe bağlı)</span>}
              </li>
            ))}
          </ul>
        </Row>
      )}
      <Row label="Ayarlar">
        {test.retryAttempts > 0 ? `Geçici hatada ${test.retryAttempts} kez yeniden dener` : 'Tekrar deneme yok'}
        {' · '}
        {test.regressionEnabled
          ? `Regresyon açık${test.regressionIgnorePaths.length > 0 ? ` (yok sayılan: ${test.regressionIgnorePaths.join(', ')})` : ''}`
          : 'Regresyon kapalı'}
      </Row>
    </dl>
  )
}

function Row({ label, children }: { label: string; children: ReactNode }) {
  return (
    <>
      <dt className="font-normal text-muted">{label}</dt>
      <dd className="mb-0 min-w-0 break-words">{children}</dd>
    </>
  )
}

function NameValues({ items, separator }: { items: { name: string; value: string }[]; separator: string }) {
  return (
    <ul className="mb-0 list-none ps-0 font-mono">
      {items.map((item, i) => <li key={i}>{item.name}{separator}{item.value}</li>)}
    </ul>
  )
}

// Seçilen ortamlar: adres, kimlik bilgisinin maskeli özeti ve kullanılan ortam değişkenleri.
function Environments({ snapshot }: { snapshot: RunSnapshot }) {
  return (
    <div className="overflow-x-auto">
      <table className="table table-sm mb-0 text-sm">
        <thead>
          <tr>
            <th scope="col" className="ps-0">API</th>
            <th scope="col">Ortam</th>
            <th scope="col">Adres</th>
            <th scope="col">Kimlik doğrulama</th>
            <th scope="col">Kullanılan değişkenler</th>
          </tr>
        </thead>
        <tbody>
          {Object.values(snapshot.environments).map((env) => (
            <tr key={env.projectId}>
              <td className="ps-0">{env.projectName}</td>
              <td className="font-semibold">{env.name}</td>
              <td className="font-mono">{env.baseUrl}</td>
              <td>
                {env.credential === null ? (
                  <span className="text-muted">Yok</span>
                ) : (
                  <>
                    {authTypeLabels[env.credential.authType]}
                    <span className="text-muted">
                      {env.credential.username && ` · ${env.credential.username}`} · {env.credential.maskedSecret}
                    </span>
                  </>
                )}
              </td>
              <td>
                {env.variables.length === 0 ? (
                  <span className="text-muted">Yok</span>
                ) : (
                  <ul className="mb-0 list-none ps-0 font-mono">
                    {env.variables.map((v) => (
                      <li key={v.name}>
                        {v.name} = {v.secret ? <span className="text-muted">•••• (gizli)</span> : v.value}
                      </li>
                    ))}
                  </ul>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

function StartVariables({ snapshot }: { snapshot: RunSnapshot }) {
  const entries = Object.entries(snapshot.variables)
  if (entries.length === 0) return <p className="mb-0 text-sm text-muted">Yok.</p>
  return (
    <ul className="mb-0 list-none ps-0 font-mono text-sm">
      {entries.map(([name, value]) => <li key={name}>{name} = {value}</li>)}
    </ul>
  )
}

function Dataset({ snapshot }: { snapshot: RunSnapshot }) {
  const dataset = snapshot.dataset!
  const shown = dataset.rows.slice(0, SHOWN_ROWS)
  return (
    <>
      <p className="mb-2 text-sm text-muted">
        {dataset.rows.length} satır; her satır ayrı bir iterasyon olarak çalıştı.
      </p>
      <div className="overflow-x-auto">
        <table className="table table-sm mb-0 text-sm">
          <thead>
            <tr>
              <th scope="col" className="ps-0">#</th>
              {dataset.columns.map((column) => (
                <th key={column} scope="col">
                  <span className="font-mono">{column}</span>
                  <span className="ms-1 font-normal text-muted">({columnTypeLabels[dataset.columnTypes[column] ?? 'TEXT']})</span>
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {shown.map((row, i) => (
              <tr key={i}>
                <td className="ps-0 text-muted">{i + 1}</td>
                {dataset.columns.map((column) => <td key={column} className="font-mono">{row[column] ?? ''}</td>)}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {dataset.rows.length > SHOWN_ROWS && (
        <p className="mb-0 mt-2 text-xs text-muted">
          İlk {SHOWN_ROWS} satır gösteriliyor; tamamı için JSON'u indirin.
        </p>
      )}
    </>
  )
}

// Senaryoda adımlarda ilk geçtikleri, test setinde çalıştıkları sıra; tek testte tek test.
function orderedTests(kind: RunKind, snapshot: RunSnapshot): TestCase[] {
  let ids: number[]
  if (kind === 'SCENARIO' && snapshot.definition) {
    ids = (snapshot.definition as ScenarioDefinition).steps
      .map((s) => s.testCaseId)
      .filter((id): id is number => id !== null)
  } else if (kind === 'SUITE' && snapshot.definition) {
    ids = (snapshot.definition as SuiteDefinition).testCaseIds
  } else {
    ids = Object.values(snapshot.testCases).map((t) => t.id)
  }
  // Set: aynı test iki adımda geçse de bir kez.
  return [...new Set(ids)].map((id) => snapshot.testCases[id]).filter((t): t is TestCase => t !== undefined)
}

// Kopyayı dosya olarak indirir (ör. bir hatayı bildirirken eklemek ya da iki çalıştırmayı başka araçla karşılaştırmak
// için). Blob: tarayıcıda bellekteki bir dosya; geçici bir bağlantıyla indirilir, sonra bağlantı serbest bırakılır.
function download(snapshot: RunSnapshot, runId: number) {
  const blob = new Blob([JSON.stringify(snapshot, null, 2)], { type: 'application/json' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `calistirma-${runId}-tanim.json`
  link.click()
  URL.revokeObjectURL(url)
}
