"use strict";

const crypto = require("node:crypto");
const fs = require("node:fs");
const path = require("node:path");
const zlib = require("node:zlib");

// ---- CRC32 for standard ZIP archives ----
const CRC32_TABLE = (() => {
  const table = new Uint32Array(256);
  for (let i = 0; i < 256; i++) {
    let c = i;
    for (let k = 0; k < 8; k++) {
      c = (c & 1) !== 0 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    }
    table[i] = c >>> 0;
  }
  return table;
})();

function crc32(buf) {
  let crc = 0xffffffff;
  for (let i = 0; i < buf.length; i++) {
    crc = CRC32_TABLE[(crc ^ buf[i]) & 0xff] ^ (crc >>> 8);
  }
  return (crc ^ 0xffffffff) >>> 0;
}

function collectFilesRecursive(rootDir, currentDir = rootDir, excludedNames = new Set()) {
  const results = [];
  const entries = fs.readdirSync(currentDir, { withFileTypes: true });
  entries.sort((a, b) => a.name.localeCompare(b.name));
  for (const entry of entries) {
    if (excludedNames.has(entry.name) || entry.name === ".DS_Store" || entry.name === "Thumbs.db") {
      continue;
    }
    const fullPath = path.join(currentDir, entry.name);
    const relPath = path.relative(rootDir, fullPath).split(path.sep).join("/");
    if (entry.isDirectory()) {
      results.push(...collectFilesRecursive(rootDir, fullPath, excludedNames));
    } else if (entry.isFile()) {
      results.push({ fullPath, relPath });
    }
  }
  return results;
}

/**
 * Builds a standards-compliant ZIP archive Buffer from a directory (zero external deps).
 */
function buildZipFromDirectory(extensionDir, excludedNames = new Set(["README.md", ".git"])) {
  const files = collectFilesRecursive(extensionDir, extensionDir, excludedNames);
  const localParts = [];
  const centralParts = [];
  let offset = 0;

  // Fixed DOS timestamp (2025-01-01 00:00:00) for reproducible deterministic ZIPs
  const dosTime = 0x0000;
  const dosDate = ((2025 - 1980) << 9) | (1 << 5) | 1;

  for (const file of files) {
    const rawData = fs.readFileSync(file.fullPath);
    const deflated = zlib.deflateRawSync(rawData, { level: 9 });
    const useDeflate = deflated.length < rawData.length;
    const compData = useDeflate ? deflated : rawData;
    const method = useDeflate ? 8 : 0;
    const crc = crc32(rawData);
    const nameBuf = Buffer.from(file.relPath, "utf8");

    // Local file header (30 bytes + name + data)
    const localHeader = Buffer.alloc(30);
    localHeader.writeUInt32LE(0x04034b50, 0); // local file header signature
    localHeader.writeUInt16LE(20, 4); // version needed (2.0)
    localHeader.writeUInt16LE(0x0800, 6); // UTF-8 filename flag
    localHeader.writeUInt16LE(method, 8);
    localHeader.writeUInt16LE(dosTime, 10);
    localHeader.writeUInt16LE(dosDate, 12);
    localHeader.writeUInt32LE(crc, 14);
    localHeader.writeUInt32LE(compData.length, 18);
    localHeader.writeUInt32LE(rawData.length, 22);
    localHeader.writeUInt16LE(nameBuf.length, 26);
    localHeader.writeUInt16LE(0, 28); // extra field length

    localParts.push(localHeader, nameBuf, compData);

    // Central directory header (46 bytes + name)
    const centralHeader = Buffer.alloc(46);
    centralHeader.writeUInt32LE(0x02014b50, 0); // central file header signature
    centralHeader.writeUInt16LE(20, 4); // version made by
    centralHeader.writeUInt16LE(20, 6); // version needed
    centralHeader.writeUInt16LE(0x0800, 8); // UTF-8 flag
    centralHeader.writeUInt16LE(method, 10);
    centralHeader.writeUInt16LE(dosTime, 12);
    centralHeader.writeUInt16LE(dosDate, 14);
    centralHeader.writeUInt32LE(crc, 16);
    centralHeader.writeUInt32LE(compData.length, 20);
    centralHeader.writeUInt32LE(rawData.length, 24);
    centralHeader.writeUInt16LE(nameBuf.length, 28);
    centralHeader.writeUInt16LE(0, 30); // extra length
    centralHeader.writeUInt16LE(0, 32); // comment length
    centralHeader.writeUInt16LE(0, 34); // disk number start
    centralHeader.writeUInt16LE(0, 36); // internal attrs
    centralHeader.writeUInt32LE(0, 38); // external attrs
    centralHeader.writeUInt32LE(offset, 42); // relative offset of local header

    centralParts.push(centralHeader, nameBuf);
    offset += localHeader.length + nameBuf.length + compData.length;
  }

  const centralDir = Buffer.concat(centralParts);
  const endOfCentralDir = Buffer.alloc(22);
  endOfCentralDir.writeUInt32LE(0x06054b50, 0); // EOCD signature
  endOfCentralDir.writeUInt16LE(0, 4); // disk number
  endOfCentralDir.writeUInt16LE(0, 6); // central dir start disk
  endOfCentralDir.writeUInt16LE(files.length, 8);
  endOfCentralDir.writeUInt16LE(files.length, 10);
  endOfCentralDir.writeUInt32LE(centralDir.length, 12);
  endOfCentralDir.writeUInt32LE(offset, 16);
  endOfCentralDir.writeUInt16LE(0, 20); // comment length

  return Buffer.concat([...localParts, centralDir, endOfCentralDir]);
}

// ---- Minimal Protobuf Wire Encoder for Chromium CRX3 (crx3.proto) ----
function encodeVarint(value) {
  let v = BigInt(value);
  const bytes = [];
  while (v >= 0x80n) {
    bytes.push(Number((v & 0x7fn) | 0x80n));
    v >>= 7n;
  }
  bytes.push(Number(v));
  return Buffer.from(bytes);
}

function encodeLengthDelimitedField(fieldNumber, payloadBuf) {
  const tag = (BigInt(fieldNumber) << 3n) | 2n; // wire type 2 = length-delimited
  return Buffer.concat([encodeVarint(tag), encodeVarint(payloadBuf.length), payloadBuf]);
}

/**
 * Converts the 16-byte CRX ID into Chrome's 32-character a-p extension ID.
 */
function crxIdBytesToExtensionId(crxIdBytes) {
  const hex = crxIdBytes.toString("hex");
  let out = "";
  for (let i = 0; i < hex.length; i++) {
    const nibble = parseInt(hex[i], 16);
    out += String.fromCharCode(97 + nibble); // 'a'..'p'
  }
  return out;
}

/**
 * Loads an existing RSA-2048 signing key or creates and persists one.
 */
function getOrCreateSigningKeyPem(keyFilePath) {
  if (keyFilePath && fs.existsSync(keyFilePath)) {
    return fs.readFileSync(keyFilePath, "utf8");
  }
  const { privateKey } = crypto.generateKeyPairSync("rsa", {
    modulusLength: 2048,
    privateKeyEncoding: { type: "pkcs8", format: "pem" },
    publicKeyEncoding: { type: "spki", format: "pem" },
  });
  if (keyFilePath) {
    fs.mkdirSync(path.dirname(keyFilePath), { recursive: true });
    fs.writeFileSync(keyFilePath, privateKey, { encoding: "utf8", mode: 0o600 });
  }
  return privateKey;
}

/**
 * Packs a Chrome extension directory into a Chromium-verified CRX3 package.
 * Matches Chromium components/crx_file/crx_verifier.cc (RSA_PKCS1_SHA256).
 */
function packExtensionToCrx3(extensionDir, privateKeyPem) {
  const manifestPath = path.join(extensionDir, "manifest.json");
  if (!fs.existsSync(manifestPath)) {
    throw new Error(`Chrome extension manifest.json not found in ${extensionDir}`);
  }
  const manifest = JSON.parse(fs.readFileSync(manifestPath, "utf8"));
  const version = String(manifest.version || "1.0.0").trim();

  const zipBuffer = buildZipFromDirectory(extensionDir);

  const privateKeyObj = crypto.createPrivateKey(privateKeyPem);
  const publicKeyDer = crypto.createPublicKey(privateKeyObj).export({
    type: "spki",
    format: "der",
  });

  // crx_id = first 16 bytes of SHA-256(SubjectPublicKeyInfo DER)
  const crxIdBytes = crypto.createHash("sha256").update(publicKeyDer).digest().subarray(0, 16);
  const extensionId = crxIdBytesToExtensionId(crxIdBytes);

  // message SignedData { optional bytes crx_id = 1; }
  const signedHeaderData = encodeLengthDelimitedField(1, crxIdBytes);

  // Signed payload = "CRX3 SignedData\x00" + uint32le(len(signedHeaderData)) + signedHeaderData + zipBuffer
  const prefix = Buffer.from("CRX3 SignedData\0", "utf8");
  const signedLenBuf = Buffer.alloc(4);
  signedLenBuf.writeUInt32LE(signedHeaderData.length, 0);
  const signInput = Buffer.concat([prefix, signedLenBuf, signedHeaderData, zipBuffer]);

  // Chromium crx_verifier.cc maps sha256_with_rsa -> crypto::SignatureVerifier::RSA_PKCS1_SHA256
  const signature = crypto.sign("sha256", signInput, {
    key: privateKeyObj,
    padding: crypto.constants.RSA_PKCS1_PADDING,
  });

  // message AsymmetricKeyProof { optional bytes public_key = 1; optional bytes signature = 2; }
  const rsaProof = Buffer.concat([
    encodeLengthDelimitedField(1, publicKeyDer),
    encodeLengthDelimitedField(2, signature),
  ]);

  // message CrxFileHeader {
  //   repeated AsymmetricKeyProof sha256_with_rsa = 2;
  //   optional bytes signed_header_data = 10000;
  // }
  const crxFileHeader = Buffer.concat([
    encodeLengthDelimitedField(2, rsaProof),
    encodeLengthDelimitedField(10000, signedHeaderData),
  ]);

  const magic = Buffer.from("Cr24", "ascii");
  const versionBuf = Buffer.alloc(4);
  versionBuf.writeUInt32LE(3, 0);
  const headerSizeBuf = Buffer.alloc(4);
  headerSizeBuf.writeUInt32LE(crxFileHeader.length, 0);

  const crxBuffer = Buffer.concat([magic, versionBuf, headerSizeBuf, crxFileHeader, zipBuffer]);

  return {
    crxBuffer,
    extensionId,
    version,
    publicKeyBase64: publicKeyDer.toString("base64"),
  };
}

/**
 * Generates a Google Omaha v2.0 update manifest XML pointing to a CRX3 download URL.
 */
function buildUpdateManifestXml(extensionId, crxDownloadUrl, version) {
  const esc = (s) =>
    String(s || "")
      .replace(/&/g, "&amp;")
      .replace(/"/g, "&quot;")
      .replace(/'/g, "&apos;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;");
  return (
    `<?xml version='1.0' encoding='UTF-8'?>\n` +
    `<gupdate xmlns='http://www.google.com/update2/response' protocol='2.0'>\n` +
    `  <app appid='${esc(extensionId)}'>\n` +
    `    <updatecheck codebase='${esc(crxDownloadUrl)}' version='${esc(version)}' />\n` +
    `  </app>\n` +
    `</gupdate>\n`
  );
}

module.exports = {
  buildZipFromDirectory,
  getOrCreateSigningKeyPem,
  packExtensionToCrx3,
  buildUpdateManifestXml,
};
