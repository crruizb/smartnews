import { useEffect, useRef } from "react";
import { sendRecommendationEvents, type RecommendationEvent } from "../../services/apiContributions";

const queue: RecommendationEvent[] = [];
let timer: number | undefined;

function flush() {
  window.clearTimeout(timer);
  timer = undefined;
  if (!queue.length) return;
  const batch = queue.splice(0, 100);
  // Idempotent on the server. Tracking must never block navigation or voting.
  void sendRecommendationEvents(batch).catch(() =>
    sendRecommendationEvents(batch).catch(() => undefined),
  );
}

function track(event: RecommendationEvent) {
  queue.push(event);
  if (queue.length >= 100 || event.kind === "click") flush();
  else timer ??= window.setTimeout(flush, 500);
}

window.addEventListener("pagehide", flush);

export function useRecommendationTracking(visit: string | undefined, article: number) {
  const ref = useRef<HTMLElement>(null);

  useEffect(() => {
    const card = ref.current;
    if (!visit || !card || !("IntersectionObserver" in window)) return;
    let visible = false;
    let deadline: number | undefined;
    let recorded = false;

    function update() {
      window.clearTimeout(deadline);
      if (document.hidden) flush();
      if (!visible || document.hidden || recorded || !visit) return;
      deadline = window.setTimeout(() => {
        if (document.hidden) return;
        recorded = true;
        track({ visit, article, kind: "impression" });
        observer.disconnect();
      }, 1000);
    }

    const observer = new IntersectionObserver((entries) => {
      for (const entry of entries) {
        visible = entry.isIntersecting && entry.intersectionRatio >= 0.5;
        update();
      }
    }, { threshold: 0.5 });
    observer.observe(card);
    document.addEventListener("visibilitychange", update);
    return () => {
      window.clearTimeout(deadline);
      observer.disconnect();
      document.removeEventListener("visibilitychange", update);
    };
  }, [visit, article]);

  return { ref, click: () => { if (visit) track({ visit, article, kind: "click" }); } };
}
