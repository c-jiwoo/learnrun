// contracts/openapi.yaml UserRow·UserPage·UserDetail.
export type AccountStatus = "ACTIVE" | "DELETION_PENDING";

export type UserRow = {
  userId: string;
  nickname: string;
  createdAt: string;
  status: AccountStatus;
};

export type UserPage = { items: UserRow[]; page: number; hasNext: boolean };

export type UserDetail = {
  userId: string;
  nickname: string;
  createdAt: string;
  status: AccountStatus;
  deletionRequestedAt: string | null;
  purgeAt: string | null;
  consents: { kind: string; textVersion: string; agreedAt: string; withdrawnAt: string | null }[];
  stage: { currentStageNumber: number; axis: string; reachedAt: string } | null;
  runs: {
    count: number;
    completedCount: number;
    totalDistanceMeters: number;
    lastStartedAt: string | null;
  };
  engagement: { currentStreak: number; bestStreak: number; totalXp: number };
  friendCount: number;
};
