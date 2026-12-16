// Backend'deki /api/projects/{projectId}/environments uç noktalarıyla konuşan fonksiyonlar.
// projects.ts ile aynı kalıp; tek fark her fonksiyonun projectId alması (iç içe kaynak).
import { request } from './client'

// Backend'deki EnvironmentResponse record'unun karşılığı.
export type Environment = {
  id: number
  projectId: number
  name: string
  baseUrl: string
  // Kimlik bilgisi yoksa null.
  credential: CredentialSummary | null
  // Ortam değişkenleri ({{env.ad}}, gizliyse {{secret.ad}}), ada göre sıralı.
  variables: EnvironmentVariable[]
  createdAt: string
  updatedAt: string
}

// Ortamın değişkeni. Gizliyse değeri hiç dönmez (null); şifreli saklanır, sonuçlarda maskelenir.
export type EnvironmentVariable = {
  name: string
  secret: boolean
  value: string | null
}

// Backend'deki EnvironmentRequest record'unun karşılığı. Hem oluşturma hem güncellemede kullanılır.
export type EnvironmentRequest = {
  name: string
  baseUrl: string
}

// Çok projeli bir çalıştırmada bir projenin hangi ortamda çalıştığı (backend'deki EnvironmentChoice).
export type EnvironmentChoice = {
  projectId: number
  projectName: string
  environmentId: number
  environmentName: string
}

// Ekranda gösterilecek kısa ortam metni. Tek proje: "DEV". Birden çok: "Auth: DEV, PayHub: TEST".
// fallback: eski (V14 öncesi) kayıtlarda environments yok, yalnızca environmentName var.
export function environmentsLabel(choices: EnvironmentChoice[] | undefined, fallback?: string): string {
  if (!choices || choices.length === 0) return fallback ?? ''
  if (choices.length === 1) return choices[0].environmentName
  return choices.map((c) => `${c.projectName}: ${c.environmentName}`).join(', ')
}

// Ortak yol parçası: her fonksiyonda aynı adresi tekrar yazmamak için.
function basePath(projectId: number): string {
  return `/api/projects/${projectId}/environments`
}

export function listEnvironments(projectId: number): Promise<Environment[]> {
  return request<Environment[]>(basePath(projectId))
}

export function createEnvironment(projectId: number, body: EnvironmentRequest): Promise<Environment> {
  return request<Environment>(basePath(projectId), { method: 'POST', body: JSON.stringify(body) })
}

export function updateEnvironment(projectId: number, id: number, body: EnvironmentRequest): Promise<Environment> {
  return request<Environment>(`${basePath(projectId)}/${id}`, { method: 'PUT', body: JSON.stringify(body) })
}

export function deleteEnvironment(projectId: number, id: number): Promise<void> {
  return request<void>(`${basePath(projectId)}/${id}`, { method: 'DELETE' })
}

// --- Kimlik bilgisi: /api/projects/{projectId}/environments/{id}/credential ---

// TypeScript "union type": değer yalnızca bu metinlerden biri olabilir. Backend'deki AuthType enum'unun karşılığı.
export type AuthType = 'BEARER' | 'BASIC' | 'API_KEY' | 'OAUTH2_CLIENT_CREDENTIALS'

// Backend'deki CredentialSummary. Sırrın kendisi yok; yalnızca maskeli hali ("****abcd").
// OAuth2'de username = client id; tokenUrl ve scope yalnızca OAuth2'de dolu.
export type CredentialSummary = {
  authType: AuthType
  username: string | null
  headerName: string | null
  maskedSecret: string
  tokenUrl: string | null
  scope: string | null
}

// Backend'deki CredentialRequest. secret boş bırakılırsa (ve tip aynıysa) kayıtlı sır korunur.
export type CredentialRequest = {
  authType: AuthType
  username?: string
  headerName?: string
  secret?: string
  tokenUrl?: string
  scope?: string
}

// Backend'deki TokenTestResponse: alınan token'ın yalnızca maskeli hali ve süresi.
export type TokenTestResult = {
  maskedToken: string
  expiresIn: number | null
  scope: string | null
}

// Kayıtlı OAuth2 ayarlarıyla token sunucusundan token almayı dener. Başarısızsa hata mesajı sebebi söyler
// (ör. "Token alınamadı: token adresi HTTP 401 döndü (invalid_client)").
export function testToken(projectId: number, environmentId: number): Promise<TokenTestResult> {
  return request<TokenTestResult>(`${basePath(projectId)}/${environmentId}/credential/token-test`, {
    method: 'POST',
  })
}

export function saveCredential(projectId: number, environmentId: number, body: CredentialRequest): Promise<Environment> {
  return request<Environment>(`${basePath(projectId)}/${environmentId}/credential`, {
    method: 'PUT',
    body: JSON.stringify(body),
  })
}

export function deleteCredential(projectId: number, environmentId: number): Promise<void> {
  return request<void>(`${basePath(projectId)}/${environmentId}/credential`, { method: 'DELETE' })
}

// --- Değişkenler: /api/projects/{projectId}/environments/{id}/variables ---

// Kaydederken gönderilen değişken. Gizli değişkenin değeri boşsa kayıtlı gizli değer korunur.
export type EnvironmentVariableInput = {
  name: string
  value: string
  secret: boolean
}

// Ortamın TÜM değişkenlerini verilen listeyle değiştirir: listede olmayan değişken silinir.
export function saveVariables(
  projectId: number,
  environmentId: number,
  variables: EnvironmentVariableInput[],
): Promise<Environment> {
  return request<Environment>(`${basePath(projectId)}/${environmentId}/variables`, {
    method: 'PUT',
    body: JSON.stringify({ variables }),
  })
}
