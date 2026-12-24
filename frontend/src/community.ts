export function tagsText(value: string) {
  const tags = value
    .split(/[,，]/)
    .map((x) => x.trim())
    .filter(Boolean);
  if (tags.length > 6 || tags.some((x) => [...x].length > 16))
    throw Error("最多 6 个标签，每个标签最多 16 字");
  return tags.join(",");
}
export function threads<T extends { id: number; parentId: number | null }>(
  list: T[],
) {
  const groups = new Map<number, T[]>();
  for (const item of list) if (!item.parentId) groups.set(item.id, [item]);
  for (const item of list)
    if (item.parentId) groups.get(item.parentId)?.push(item);
  return [...groups.values()];
}
export function dateText(text: string) {
  return new Date(text).toLocaleString("zh-CN", {
    dateStyle: "medium",
    timeStyle: "short",
  });
}
