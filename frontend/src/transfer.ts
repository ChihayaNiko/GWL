// A panel owns one submission. A retry after a lost response keeps its request ID.
export function submissionKey() {
  let previous = "";
  let key = "";
  return (data: object) => {
    const payload = JSON.stringify(data);
    if (payload !== previous) {
      previous = payload;
      key = crypto.randomUUID();
    }
    return key;
  };
}

// Keep native browser downloads, including retries of the exact same URL.
export function markDownload(event: Event) {
  const anchor = event.currentTarget as HTMLAnchorElement;
  const url = new URL(anchor.href);
  url.searchParams.set("requestId", crypto.randomUUID());
  anchor.href = url.href;
}
