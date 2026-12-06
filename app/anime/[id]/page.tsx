// static export (APK/IPA shells): the detail page is a client component
// rendering from the URL param; this server wrapper only provides
// generateStaticParams so `output: export` accepts the dynamic segment.
import AnimeClient from "./AnimeClient";

export function generateStaticParams() {
  return [{ id: "0" }];
}

export default function AnimeDetailPage() {
  return <AnimeClient />;
}
