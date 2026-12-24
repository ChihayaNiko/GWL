export const metrics = {
  previews: "预览",
  downloads: "下载",
  hearts: "点赞",
  stars: "收藏",
  comments: "评论",
};
export type Metric = keyof typeof metrics;
export type Counts = Record<Metric, number>;
export type Daily = Counts & { date: string };
export type StudioData = {
  totals: Counts & { works: number; followers: number };
  daily: Daily[];
  items: (Counts & {
    id: number;
    title: string;
    game: string;
    version: number;
  })[];
};
export function series(rows: Daily[], key: Metric) {
  const values = rows.map((row) => row[key]);
  const peak = Math.max(0, ...values);
  return {
    peak,
    total: values.reduce((sum, n) => sum + n, 0),
    heights: values.map((n) => (100 * n) / (peak || 1)),
  };
}
export function connectWorks<
  T extends { id: number },
  W extends { id: number },
>(rows: T[], works: W[]) {
  const index = new Map(works.map((w) => [w.id, w]));
  return rows.flatMap((row) => {
    const work = index.get(row.id);
    return work ? [{ ...row, work }] : [];
  });
}
