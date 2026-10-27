import { FeatureSection } from "./components/feature-section";
import { HeroSection } from "./components/hero-section";

/** 랜딩(/) 화면 전체. 섹션을 추가할 때는 components/에 만들고 여기서 순서대로 놓는다. */
export function LandingPage() {
  return (
    <main className="flex-1">
      <HeroSection />
      <FeatureSection />
    </main>
  );
}
