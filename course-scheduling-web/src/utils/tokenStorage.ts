import type { TeacherVO } from '@/types/teacher'

/**
 * 本地会话持久化（localStorage）。
 * 安全口径：token 与教师画像不再明文落库，统一加密后存储（`enc:v1:` WebCrypto AES-GCM，
 * 不支持 SubtleCrypto 的环境退回 `enc:v0:` 流加密混淆，均不落明文）。
 * 密钥随机生成并单独存放在 `css.auth.key`（仅用于避免明文被直接读取/复制；
 * 真正的 XSS 防护依赖 CSP）。启动时由 main.ts 先 await initAuthStorage() 再挂载应用。
 */
export const AUTH_STORAGE_KEY = 'css.auth'
const AUTH_KEY_STORAGE_KEY = 'css.auth.key'
const ENC_V1_PREFIX = 'enc:v1:'
const ENC_V0_PREFIX = 'enc:v0:'

export interface PersistedAuth {
  token: string
  teacher: TeacherVO | null
}

let memory: PersistedAuth | null = null
/** 最近一次成功解密/写入对应的 localStorage 原文，用于识别外部修改或清除 */
let memoryRaw: string | null = null

const storage = (): Storage | null => {
  try {
    return typeof window !== 'undefined' ? window.localStorage : null
  } catch {
    return null
  }
};

const readRaw = (): string | null => {
  const store = storage()
  if (!store) return null
  try {
    return store.getItem(AUTH_STORAGE_KEY)
  } catch {
    return null
  }
};

const parseAuth = (raw: string | null): PersistedAuth | null => {
  if (!raw) return null
  try {
    const parsed = JSON.parse(raw) as Partial<PersistedAuth> | null
    if (!parsed || typeof parsed !== 'object' || typeof parsed.token !== 'string' || !parsed.token) {
      return null
    }
    const teacher = parsed.teacher && typeof parsed.teacher === 'object' ? parsed.teacher : null
    return { token: parsed.token, teacher }
  } catch {
    return null
  }
};

/* ------------------------------ 密钥与加解密 ------------------------------ */

const subtle = (): SubtleCrypto | null => {
  try {
    const c = globalThis.crypto as Crypto | undefined
    return c && c.subtle ? c.subtle : null
  } catch {
    return null
  }
};

const bytesToBase64 = (bytes: Uint8Array): string => {
  let binary = ''
  for (let i = 0; i < bytes.length; i += 1) binary += String.fromCharCode(bytes[i])
  return btoa(binary)
};

const base64ToBytes = (text: string): Uint8Array => {
  const binary = atob(text)
  const bytes = new Uint8Array(binary.length)
  for (let i = 0; i < binary.length; i += 1) bytes[i] = binary.charCodeAt(i)
  return bytes
};

const randomBytes = (length: number): Uint8Array => {
  const bytes = new Uint8Array(length)
  globalThis.crypto.getRandomValues(bytes)
  return bytes
};

/** 读取或生成随机 32 字节存储密钥（base64 存放于 localStorage 独立 key）。 */
const rawKey = (): Uint8Array => {
  const store = storage()
  try {
    const existing = store?.getItem(AUTH_KEY_STORAGE_KEY)
    if (existing) return base64ToBytes(existing)
  } catch {
    // 继续生成
  }
  const key = randomBytes(32)
  try {
    store?.setItem(AUTH_KEY_STORAGE_KEY, bytesToBase64(key))
  } catch {
    // 存储不可用时仍可用内存密钥完成本次会话
  }
  return key
};

/** 同步流加密兜底（无 SubtleCrypto 环境）：明文 XOR 随机 nonce 派生密钥流。 */
const xorCipher = (bytes: Uint8Array, key: Uint8Array, nonce: Uint8Array): Uint8Array => {
  const out = new Uint8Array(bytes.length)
  let state = 0x811c9dc5
  for (let i = 0; i < key.length; i += 1) state = Math.imul(state ^ key[i], 0x01000193) >>> 0
  for (let i = 0; i < nonce.length; i += 1) state = Math.imul(state ^ nonce[i], 0x01000193) >>> 0
  for (let i = 0; i < bytes.length; i += 1) {
    state = Math.imul(state ^ (state >>> 13), 0x01000193) >>> 0
    out[i] = bytes[i] ^ ((state >>> 24) & 0xff)
  }
  return out
};

/** 同步流加密写入（所有环境立即可用，避免异步写入窗口导致状态不一致）。 */
const encryptV0 = (plain: string): string => {
  const key = rawKey()
  const nonce = randomBytes(12)
  const cipher = xorCipher(new TextEncoder().encode(plain), key, nonce)
  return `${ENC_V0_PREFIX}${bytesToBase64(nonce)}.${bytesToBase64(cipher)}`
};

/** WebCrypto AES-GCM 加密（可用时升级存储强度）。 */
const encryptV1 = async (plain: string): Promise<string> => {
  const key = rawKey()
  const s = subtle()
  if (!s) throw new Error('SubtleCrypto unavailable')
  const iv = randomBytes(12)
  const cryptoKey = await s.importKey('raw', key, { name: 'AES-GCM' }, false, ['encrypt'])
  const ct = new Uint8Array(await s.encrypt({ name: 'AES-GCM', iv }, cryptoKey, new TextEncoder().encode(plain)))
  return `${ENC_V1_PREFIX}${JSON.stringify({ iv: bytesToBase64(iv), ct: bytesToBase64(ct) })}`
};

const decrypt = async (raw: string): Promise<string | null> => {
  try {
    const key = rawKey()
    if (raw.startsWith(ENC_V1_PREFIX)) {
      const s = subtle()
      if (!s) return null
      const envelope = JSON.parse(raw.slice(ENC_V1_PREFIX.length)) as { iv: string; ct: string }
      const cryptoKey = await s.importKey('raw', key, { name: 'AES-GCM' }, false, ['decrypt'])
      const plain = await s.decrypt(
        { name: 'AES-GCM', iv: base64ToBytes(envelope.iv) },
        cryptoKey,
        base64ToBytes(envelope.ct),
      )
      return new TextDecoder().decode(plain)
    }
    if (raw.startsWith(ENC_V0_PREFIX)) {
      const [noncePart, ctPart] = raw.slice(ENC_V0_PREFIX.length).split('.')
      if (!noncePart || !ctPart) return null
      const plain = xorCipher(base64ToBytes(ctPart), key, base64ToBytes(noncePart))
      return new TextDecoder().decode(plain)
    }
    return null
  } catch {
    return null
  }
};

/* ------------------------------ 持久化操作 ------------------------------ */

let writeSeq = 0

/** 写入本地后异步升级为 AES-GCM 密文；期间若被新写入/清除/外部清除则放弃升级。 */
const upgradeToAes = async (seq: number, value: PersistedAuth): Promise<void> => {
  if (!subtle()) return
  try {
    const encrypted = await encryptV1(JSON.stringify({ token: value.token, teacher: value.teacher }))
    if (seq !== writeSeq) return
    const store = storage()
    if (!store || store.getItem(AUTH_STORAGE_KEY) === null) return
    store.setItem(AUTH_STORAGE_KEY, encrypted)
    memoryRaw = encrypted
  } catch {
    // 升级失败保留同步密文
  }
};

/** 应用启动时调用：解密并加载已持久化的会话（兼容旧明文格式并自动迁移为加密）。 */
export const initAuthStorage = async (): Promise<void> => {
  const store = storage()
  if (!store) {
    memory = null
    memoryRaw = null
    return
  }
  let raw: string | null = null
  try {
    raw = store.getItem(AUTH_STORAGE_KEY)
  } catch {
    raw = null
  }
  if (!raw) {
    memory = null
    memoryRaw = null
    return
  }
  if (raw.startsWith(ENC_V1_PREFIX) || raw.startsWith(ENC_V0_PREFIX)) {
    const plain = await decrypt(raw)
    const parsed = parseAuth(plain)
    if (parsed) {
      memory = parsed
      memoryRaw = raw
    } else {
      memory = null
      memoryRaw = null
      try {
        store.removeItem(AUTH_STORAGE_KEY)
      } catch {
        // 忽略
      }
    }
    return
  }
  // 旧明文格式：解析后立即迁移为加密存储
  const legacy = parseAuth(raw)
  if (legacy) {
    memory = legacy
    memoryRaw = raw
    saveAuth(legacy)
    await upgradeToAes(writeSeq, legacy)
  } else {
    try {
      store.removeItem(AUTH_STORAGE_KEY)
    } catch {
      // 忽略
    }
  }
};

/** 读取本地会话；存储被外部清除时返回 null。 */
export const loadAuth = (): PersistedAuth | null => {
  const raw = readRaw()
  if (raw === null) {
    memory = null
    memoryRaw = null
    return null
  }
  if (raw.startsWith(ENC_V1_PREFIX) || raw.startsWith(ENC_V0_PREFIX)) {
    return memoryRaw === raw ? memory : null
  }
  // 兼容尚未迁移的旧明文（正常启动已由 initAuthStorage 迁移）
  return parseAuth(raw)
};

// eslint-disable-next-line func-style -- 声明前存在调用，依赖函数提升
export function saveAuth(value: PersistedAuth): void {
  const normalized: PersistedAuth = { token: value.token, teacher: value.teacher }
  memory = normalized
  const store = storage()
  if (!store) return
  const seq = ++writeSeq
  try {
    const encrypted = encryptV0(JSON.stringify({ token: normalized.token, teacher: normalized.teacher }))
    store.setItem(AUTH_STORAGE_KEY, encrypted)
    memoryRaw = encrypted
  } catch {
    // 存储不可用（隐私模式 / 配额满）时忽略，内存态仍可用
    return
  }
  void upgradeToAes(seq, normalized)
}

export const clearAuthStorage = (): void => {
  memory = null
  memoryRaw = null
  writeSeq += 1
  const store = storage()
  if (!store) return
  try {
    store.removeItem(AUTH_STORAGE_KEY)
  } catch {
    // 忽略
  }
};

export const getToken = (): string | null => {
  return loadAuth()?.token ?? null
};
