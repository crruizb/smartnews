import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { ReactQueryDevtools } from "@tanstack/react-query-devtools";
import { BrowserRouter, Navigate, Routes, Route } from "react-router";
import Contributions from "./pages/Contributions";
import ContributionDetail from "./pages/ContributionDetail";
import AppLayout from "./ui/AppLayout";
import { Toaster } from "react-hot-toast";

import { lazy, Suspense } from "react";

const Analytics = lazy(() => import("./pages/Analytics"));
const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      // staleTime: 60 * 1000,
      staleTime: 0,
    },
  },
});

function App() {
  return (
    <QueryClientProvider client={queryClient}>
      <ReactQueryDevtools initialIsOpen={false} />
      <BrowserRouter>
        <Routes>
          <Route element={<AppLayout />}>
            <Route path="/admin/analytics" element={
              <Suspense fallback={<div className="container-page py-12">…</div>}><Analytics /></Suspense>
            } />
            <Route index element={<Navigate replace to="contributions" />} />
            <Route path="/contributions" element={<Contributions />} />
            <Route path="/contributions/:id" element={<ContributionDetail />} />
          </Route>
        </Routes>
      </BrowserRouter>
      <Toaster
        position="top-center"
        gutter={12}
        containerStyle={{ margin: "8px" }}
        toastOptions={{
          success: {
            duration: 3000,
          },
          error: {
            duration: 5000,
          },
          style: {
            fontSize: "16px",
            maxWidth: "500px",
            padding: "16px 24px",
          },
        }}
      />
    </QueryClientProvider>
  );
}

export default App;
