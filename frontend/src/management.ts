export interface Report {
  id: number;
  work: number;
  rights?: string;
  version?: number;
  title: string;
  reason: string;
  detail: string;
  status: "pending" | "remove" | "dismiss";
  decision: string;
  reporter: string;
  createdAt: string | null;
}
export interface Subscription {
  id: number;
  title: string;
  version: number;
  seenVersion: number;
  updated: boolean;
  active: boolean;
  author: string;
  game: string;
}
export const outcomes = {
  pending: "待处理",
  remove: "已下架",
  dismiss: "已驳回",
};
export function validReason(reason: string) {
  return !!reason.trim() && [...reason.trim()].length <= 300;
}
export function canReview(r: Report, queue: string) {
  if (queue === "claims")
    return r.reason === "版权侵权" && r.status === "pending";
  return queue === "history" ? r.status !== "pending" : r.status === "pending";
}
export function canReadVersion(sub: Subscription, version: number) {
  return sub.active && version > sub.seenVersion && version <= sub.version;
}
export function readerPosition(index: number, length: number) {
  return Math.max(0, Math.min(index, length - 1));
}
