export interface Message {
  id: string;
  seq: number;
  line: number;
  user: number;
  nickname: string;
  text: string;
}
export interface Flagged extends Pick<
  Message,
  "id" | "user" | "nickname" | "text"
> {
  reason: string;
}
export function mergeLine(
  line: number,
  history: Message[],
  incoming: Message[],
  deleted: Set<string>,
) {
  const items = new Map<string, Message>();
  for (const item of [...history, ...incoming]) {
    if (item.line === line && !deleted.has(item.id)) items.set(item.id, item);
  }
  return [...items.values()].sort((a, b) => a.seq - b.seq).slice(-100);
}
export function validMessage(text: string) {
  return (
    !!text.trim() &&
    [...text].length <= 80 &&
    !/[<>\p{C}]|(?:data|javascript|https?|file)\s*:/iu.test(text)
  );
}
