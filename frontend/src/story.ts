export interface Story {
  title: string;
  mode: "side" | "after";
  source: { scene: string; summary: string };
  turns: { speaker: string; text: string }[];
}
function fields(v: unknown, keys: string[]) {
  if (
    !v ||
    typeof v !== "object" ||
    Object.keys(v).length !== keys.length ||
    !keys.every((k) => Object.hasOwn(v, k))
  )
    throw Error("字段不符合 GWL v1 格式，请检查是否含有附件或缺失字段");
}
function clean(v: unknown, max: number) {
  if (
    typeof v !== "string" ||
    !v.trim() ||
    [...v].length > max ||
    /[<>\p{C}]|(?:data|javascript|https?|file)\s*:|[a-z0-9+/]{100}/iu.test(v)
  )
    throw Error("文本为空、过长或含链接、标记、控制字符或编码素材");
}
// Keep the original bytes as text for authoritative duplicate-key and integer checks on the server.
export function inspect(raw: string): Story {
  const s = JSON.parse(raw);
  if (s?.kind !== "story") throw Error("仅接收 story，私人 save 禁止分享");
  fields(s, [
    "format",
    "version",
    "kind",
    "title",
    "source",
    "mode",
    "turns",
    "cursor",
  ]);
  if (
    s.format !== "gwl" ||
    s.version !== 1 ||
    !["side", "after"].includes(s.mode)
  )
    throw Error("不符合 GWL v1");
  clean(s.title, 80);
  fields(s.source, ["scene", "summary"]);
  clean(s.source.scene, 160);
  clean(s.source.summary, 500);
  if (!Array.isArray(s.turns) || !s.turns.length || s.turns.length > 2000)
    throw Error("需 1–2000 条对白");
  for (const t of s.turns) {
    fields(t, ["speaker", "text"]);
    clean(t.speaker, 40);
    clean(t.text, 2000);
  }
  if (!Number.isInteger(s.cursor) || s.cursor < 0 || s.cursor >= s.turns.length)
    throw Error("cursor 超出对白范围");
  return s;
}

// Only the explicitly selected file is decoded. The server accepts plain v1 JSON.
export async function readStoryFile(file: File): Promise<string> {
  const limit = 1024 * 1024;
  if (!/\.gwl$/i.test(file.name) || file.size > 4 * limit)
    throw Error("请选择不超过 4 MiB 的 .gwl 文件");
  const prefix = new Uint8Array(await file.slice(0, 2).arrayBuffer());
  const gzip = prefix[0] === 31 && prefix[1] === 139;
  if (gzip && typeof DecompressionStream === "undefined")
    throw Error("当前浏览器不支持 GZIP，请使用未压缩的分享剧情");
  const stream = gzip
    ? file.stream().pipeThrough(new DecompressionStream("gzip"))
    : file.stream();
  const reader = stream.getReader();
  const decoder = new TextDecoder("utf-8", { fatal: true, ignoreBOM: true });
  let size = 0, raw = "";
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      size += value.byteLength;
      if (size > limit) {
        await reader.cancel();
        throw Error("分享剧情解压后最多 1 MiB");
      }
      raw += decoder.decode(value, { stream: true });
    }
    return raw + decoder.decode();
  } catch (e) {
    if (e instanceof TypeError) throw Error("请检查 UTF-8 编码或压缩文件是否完整");
    throw e;
  } finally {
    reader.releaseLock();
  }
}
