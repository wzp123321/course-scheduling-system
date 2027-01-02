/**
 * 本地缓存轻量加密（同步，纯 TS，无外部依赖）。
 * 存储格式：`enc:v1:<base64 nonce>.<base64 cipher>`；密钥由应用常量派生，
 * 用于避免 token / 教师信息在本地 storage 中以明文直接可见（防随手读取/复制）。
 * 兼容读取旧明文（无 `enc:` 前缀时按原文返回，下次写入自动迁移为密文）。
 */

const PREFIX = 'enc:v1:';
const KEY = 'css-local-cache-key-2027-v1';

const utf8Encode = (text: string): number[] => {
  const bytes: number[] = [];
  for (let i = 0; i < text.length; i += 1) {
    let code = text.charCodeAt(i);
    if (code >= 0xd800 && code <= 0xdbff && i + 1 < text.length) {
      const next = text.charCodeAt(i + 1);
      if (next >= 0xdc00 && next <= 0xdfff) {
        code = ((code - 0xd800) << 10) + (next - 0xdc00) + 0x10000;
        i += 1;
      }
    }
    if (code < 0x80) {
      bytes.push(code);
    } else if (code < 0x800) {
      bytes.push(0xc0 | (code >> 6), 0x80 | (code & 0x3f));
    } else if (code < 0x10000) {
      bytes.push(0xe0 | (code >> 12), 0x80 | ((code >> 6) & 0x3f), 0x80 | (code & 0x3f));
    } else {
      bytes.push(
        0xf0 | (code >> 18),
        0x80 | ((code >> 12) & 0x3f),
        0x80 | ((code >> 6) & 0x3f),
        0x80 | (code & 0x3f)
      );
    }
  }
  return bytes;
};

const utf8Decode = (bytes: number[]): string => {
  let out = '';
  let i = 0;
  while (i < bytes.length) {
    const first = bytes[i];
    if (first < 0x80) {
      out += String.fromCharCode(first);
      i += 1;
    } else if ((first & 0xe0) === 0xc0 && i + 1 < bytes.length) {
      out += String.fromCharCode(((first & 0x1f) << 6) | (bytes[i + 1] & 0x3f));
      i += 2;
    } else if ((first & 0xf0) === 0xe0 && i + 2 < bytes.length) {
      out += String.fromCharCode(
        ((first & 0x0f) << 12) | ((bytes[i + 1] & 0x3f) << 6) | (bytes[i + 2] & 0x3f)
      );
      i += 3;
    } else if ((first & 0xf8) === 0xf0 && i + 3 < bytes.length) {
      const cp =
        ((first & 0x07) << 18) |
        ((bytes[i + 1] & 0x3f) << 12) |
        ((bytes[i + 2] & 0x3f) << 6) |
        (bytes[i + 3] & 0x3f);
      const offset = cp - 0x10000;
      out += String.fromCharCode(0xd800 + (offset >> 10), 0xdc00 + (offset & 0x3ff));
      i += 4;
    } else {
      // 非法字节直接丢弃，避免解码死循环
      i += 1;
    }
  }
  return out;
};

const B64_CHARS = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';

const toBase64 = (bytes: number[]): string => {
  let out = '';
  for (let i = 0; i < bytes.length; i += 3) {
    const b0 = bytes[i];
    const b1 = i + 1 < bytes.length ? bytes[i + 1] : 0;
    const b2 = i + 2 < bytes.length ? bytes[i + 2] : 0;
    out += B64_CHARS[b0 >> 2];
    out += B64_CHARS[((b0 & 3) << 4) | (b1 >> 4)];
    out += i + 1 < bytes.length ? B64_CHARS[((b1 & 15) << 2) | (b2 >> 6)] : '=';
    out += i + 2 < bytes.length ? B64_CHARS[b2 & 63] : '=';
  }
  return out;
};

const fromBase64 = (text: string): number[] | null => {
  if (!text || /[^A-Za-z0-9+/=]/.test(text) || text.length % 4 !== 0) {
    return null;
  }
  const out: number[] = [];
  for (let i = 0; i < text.length; i += 4) {
    const c0 = B64_CHARS.indexOf(text[i]);
    const c1 = B64_CHARS.indexOf(text[i + 1]);
    const c2 = text[i + 2] === '=' ? -1 : B64_CHARS.indexOf(text[i + 2]);
    const c3 = text[i + 3] === '=' ? -1 : B64_CHARS.indexOf(text[i + 3]);
    if (c0 < 0 || c1 < 0 || (text[i + 2] !== '=' && c2 < 0) || (text[i + 3] !== '=' && c3 < 0)) {
      return null;
    }
    out.push((c0 << 2) | (c1 >> 4));
    if (c2 >= 0) out.push(((c1 & 15) << 4) | (c2 >> 2));
    if (c3 >= 0) out.push(((c2 & 3) << 6) | c3);
  }
  return out;
};

const xorCipher = (bytes: number[], nonce: number[]): number[] => {
  const keyBytes = utf8Encode(KEY);
  const out: number[] = new Array(bytes.length);
  let state = 0x811c9dc5;
  for (let i = 0; i < keyBytes.length; i += 1) state = Math.imul(state ^ keyBytes[i], 0x01000193) >>> 0;
  for (let i = 0; i < nonce.length; i += 1) state = Math.imul(state ^ nonce[i], 0x01000193) >>> 0;
  for (let i = 0; i < bytes.length; i += 1) {
    state = Math.imul(state ^ (state >>> 13), 0x01000193) >>> 0;
    out[i] = bytes[i] ^ ((state >>> 24) & 0xff);
  }
  return out;
};

const randomNonce = (): number[] => {
  const nonce: number[] = [];
  for (let i = 0; i < 12; i += 1) {
    nonce.push(Math.floor(Math.random() * 256) ^ (Date.now() >> (i % 8)) & 0xff);
  }
  return nonce;
};

/** 加密文本为可存入 storage 的字符串。 */
export const encryptStorageText = (plain: string): string => {
  const nonce = randomNonce();
  const cipher = xorCipher(utf8Encode(plain), nonce);
  return `${PREFIX}${toBase64(nonce)}.${toBase64(cipher)}`;
};

/**
 * 解密 storage 文本；无加密前缀视为旧明文直接返回；
 * 密文损坏或格式非法返回 null（调用方按未登录处理）。
 */
export const decryptStorageText = (stored: string): string | null => {
  if (typeof stored !== 'string' || stored.length === 0) {
    return '';
  }
  if (!stored.startsWith(PREFIX)) {
    return stored;
  }
  const body = stored.slice(PREFIX.length);
  const dot = body.indexOf('.');
  if (dot <= 0) {
    return null;
  }
  const nonce = fromBase64(body.slice(0, dot));
  const cipher = fromBase64(body.slice(dot + 1));
  if (!nonce || !cipher) {
    return null;
  }
  return utf8Decode(xorCipher(cipher, nonce));
};
