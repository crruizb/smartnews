import { useRecommendationTracking } from "./useRecommendationTracking";
import { Link } from "react-router";
import { Sparkles } from "lucide-react";
import { useTranslation } from "react-i18next";
import { ApiContribution } from "../../types";
import StarRate from "../../ui/StarRate";
import SourceFavicon from "./SourceFavicon";
import { absoluteTime, relativeTime } from "../../lib/format";

interface Props {
  contribution: ApiContribution;
}

export default function Contribution({ contribution }: Props) {
  const { i18n } = useTranslation();
  const {
    id,
    title,
    description,
    urlImage,
    source,
    sourceUrl,
    link,
    categories,
    pubDate,
    vote,
    reason,
  } = contribution;

  const tracking = useRecommendationTracking(contribution.visit, id);
  const visibleCategories = categories.filter(Boolean).slice(0, 2);

  return (
    <article ref={tracking.ref} className="group flex h-full flex-col overflow-hidden rounded-2xl border border-line bg-surface shadow-card transition-all duration-300 hover:-translate-y-0.5 hover:shadow-lift">
      <Link
        state={{ visit: contribution.visit }}
        onClick={tracking.click}
        onAuxClick={(event) => { if (event.button === 1) tracking.click(); }}
        to={`/contributions/${id}`}
        className="flex flex-1 flex-col focus-visible:outline-none"
      >
        {urlImage && (
          <div className="aspect-[16/9] w-full overflow-hidden bg-surface-2">
            <img
              src={urlImage}
              alt=""
              loading="lazy"
              className="h-full w-full object-cover transition-transform duration-500 ease-out group-hover:scale-[1.04]"
            />
          </div>
        )}

        <div className="flex flex-1 flex-col gap-2.5 p-4">
          <div className="flex items-center gap-2 text-xs text-muted">
            <SourceFavicon source={source} sourceUrl={sourceUrl} link={link} />
            <span className="truncate font-medium text-ink-2">{source}</span>
            <span aria-hidden="true">·</span>
            <time
              dateTime={pubDate}
              title={absoluteTime(pubDate, i18n.language)}
              className="shrink-0"
            >
              {relativeTime(pubDate, i18n.language)}
            </time>
          </div>

          {reason && (
            <p className="flex items-start gap-1.5 text-xs font-medium leading-snug text-accent-strong">
              <Sparkles className="mt-px h-3.5 w-3.5 shrink-0" aria-hidden="true" />
              <span>{reason}</span>
            </p>
          )}

          <h2 className="font-display text-lg font-semibold leading-snug text-ink transition-colors group-hover:text-accent-strong">
            {title}
          </h2>

          {description && (
            <p className="line-clamp-3 text-sm leading-relaxed text-ink-2">
              {description}
            </p>
          )}
        </div>
      </Link>

      <div className="mt-auto flex items-center justify-between gap-2 px-4 pb-4">
        <StarRate rating={vote ?? 0} newsId={id} visit={contribution.visit} />
        {visibleCategories.length > 0 && (
          <div className="flex justify-end gap-1.5 overflow-hidden">
            {visibleCategories.map((category) => (
              <span
                key={category}
                className="rounded-full bg-accent-soft px-2.5 py-0.5 text-[11px] font-medium capitalize text-accent-strong"
              >
                {category}
              </span>
            ))}
          </div>
        )}
      </div>
    </article>
  );
}
