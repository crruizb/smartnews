import { useTranslation } from "react-i18next";
import { Sparkles } from "lucide-react";
import { useRecommendations } from "./useContributions";
import ContributionGrid from "./ContributionGrid";
import { EmptyState } from "./FeedStates";

export default function RecommendationsList() {
  const { t } = useTranslation();
  const { items, isPending, error } = useRecommendations();

  if (error || (!isPending && items.length === 0)) {
    return (
      <EmptyState
        icon={<Sparkles className="h-6 w-6" aria-hidden="true" />}
        title={t("recommendations.emptyTitle", "No recommendations yet")}
        description={t(
          "recommendations.empty",
          "No recommendations available yet. Rate some articles to get personalized suggestions!",
        )}
      />
    );
  }

  return <ContributionGrid items={items} isLoading={isPending} skeletonCount={3} />;
}
