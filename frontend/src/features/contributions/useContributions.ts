import {
  useInfiniteQuery,
  useMutation,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";
import {
  getLatestContributions,
  getRatedContributions,
  getRecommendations,
  getRecommendationReasons,
  searchContributions,
  voteContribution,
  getContribution,
} from "../../services/apiContributions";
import toast from "react-hot-toast";
import { useTranslation } from "react-i18next";

export function useContributions(sourceFilter: string) {
  const { error, data, fetchNextPage, hasNextPage, isPending, isFetching } =
    useInfiniteQuery({
      queryKey: ["contributions", sourceFilter],
      queryFn: ({ pageParam = 0 }) =>
        getLatestContributions(pageParam, sourceFilter),
      initialPageParam: 0,
      getNextPageParam: (lastPage, _, lastPageParam) => {
        if (lastPage.last) {
          return undefined;
        }
        return lastPageParam + 1;
      },
    });

  return { error, data, fetchNextPage, hasNextPage, isPending, isFetching };
}

export function useRatedContributions() {
  const { error, data, fetchNextPage, hasNextPage, isPending, isFetching } =
    useInfiniteQuery({
      queryKey: ["ratedContributions"],
      queryFn: ({ pageParam = 0 }) => getRatedContributions(pageParam),
      initialPageParam: 0,
      getNextPageParam: (lastPage, _, lastPageParam) => {
        if (lastPage.last) {
          return undefined;
        }
        return lastPageParam + 1;
      },
    });

  return { error, data, fetchNextPage, hasNextPage, isPending, isFetching };
}

export function useRecommendations() {
  const { data, error, isPending } = useQuery({
    queryKey: ["recommendations"],
    queryFn: () => getRecommendations(0),
    gcTime: 0,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
  });

  // Poll only the explanations for this snapshot. Neither votes nor a late
  // re-rank should reshuffle the articles already on screen.
  const generatedAt = data?.generatedAt ?? "";
  const { data: annotations } = useQuery({
    queryKey: ["recommendationReasons", generatedAt],
    queryFn: ({ signal }) => getRecommendationReasons(generatedAt, signal),
    enabled: Boolean(data?.pending && generatedAt),
    refetchInterval: ({ state }) =>
      state.data?.pending && state.dataUpdateCount + state.errorUpdateCount < 31
        ? 3000
        : false,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
    retry: 1,
  });

  const items = (data?.content ?? []).map((article) => ({
    ...article,
    visit: data?.visit,
    reason: annotations?.reasons[article.id] ?? article.reason,
  }));
  return { error, items, isPending };
}

export function useSearchContributions(query: string) {
  const { error, data, fetchNextPage, hasNextPage, isFetching, isPending } =
    useInfiniteQuery({
      queryKey: ["searchContributions", query],
      queryFn: ({ pageParam = 0 }) => searchContributions(query, pageParam),
      initialPageParam: 0,
      enabled: query.trim().length > 0,
      getNextPageParam: (lastPage, _, lastPageParam) => {
        if (lastPage.last) {
          return undefined;
        }
        return lastPageParam + 1;
      },
    });

  return { error, data, fetchNextPage, hasNextPage, isFetching, isPending };
}

export function useContribution(id: number) {
  const { data, error, isPending } = useQuery({
    queryKey: ["contribution", id],
    queryFn: () => getContribution(id),
    enabled: Number.isFinite(id),
    retry: false,
  });

  return { data, error, isPending };
}

interface Vote {
  visit?: string;
  id: number;
  rating: number;
}

export function useVoteContribution() {
  const { t } = useTranslation();
  const queryClient = useQueryClient();
  const { mutate: voteNews } = useMutation({
    mutationFn: ({ id, rating, visit }: Vote) => voteContribution(id, rating, visit),
    onSuccess: () => {
      // The backend recomputes recommendations after a vote. Mark them stale
      // without refetching now, so the list doesn't reshuffle while being rated.
      queryClient.invalidateQueries({
        queryKey: ["recommendations"],
        refetchType: "none",
      });
      toast.success(t("vote.success"));
    },
    onError: () => {
      toast.error(t("vote.error"));
    },
  });

  return { voteNews };
}
