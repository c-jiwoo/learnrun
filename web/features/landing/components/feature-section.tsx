import { Card, Container } from "@/components/ui";

// 자리 표시 문구. 랜딩 담당이 시안에 맞춰 바꾼다.
const features = [
  { title: "실력 측정", description: "편하게 달린 기록으로 시작 스테이지를 정합니다." },
  { title: "스테이지 올리기", description: "목표 페이스를 지키면 다음 스테이지로 올라갑니다." },
  { title: "달리는 중 코치", description: "음성 안내와 메트로놈으로 페이스를 맞춰 줍니다." },
];

export function FeatureSection() {
  return (
    <section className="py-xxl">
      <Container className="grid gap-lg sm:grid-cols-3">
        {features.map((feature) => (
          <Card key={feature.title} className="flex flex-col gap-sm">
            <h2 className="text-title">{feature.title}</h2>
            <p className="text-body-small text-text-secondary">{feature.description}</p>
          </Card>
        ))}
      </Container>
    </section>
  );
}
