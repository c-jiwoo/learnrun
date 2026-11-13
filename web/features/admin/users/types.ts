// contracts/openapi.yaml UserRow·UserPage·UserDetail·ActivityPage.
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
  logUserHash: string;
  logUserHashStable: boolean;
  collected: { kind: CollectedKind; count: number; lastCollectedAt: string | null }[];
  devices: { platform: string; appVersion: string; registeredAt: string; lastSeenAt: string }[];
};

export type CollectedKind =
  | "AUTH_SESSION"
  | "RUN"
  | "CHECK_IN"
  | "MEASUREMENT"
  | "WEIGHT_RECORD"
  | "FEEDBACK_REQUEST"
  | "GOAL_CHANGE"
  | "XP_AWARD";

export type ActivityKind =
  | "SIGNED_UP"
  | "DELETION_REQUESTED"
  | "SIGNED_IN"
  | "CONSENT_AGREED"
  | "CONSENT_WITHDRAWN"
  | "RUN_STARTED"
  | "MEASUREMENT"
  | "CHECK_IN"
  | "WEIGHT_RECORDED"
  | "FEEDBACK_REQUESTED"
  | "GOAL_CHANGED"
  | "DEVICE_REGISTERED";

export type ActivityEvent = {
  occurredAt: string;
  kind: ActivityKind;
  detail: string | null;
  refId: string | null;
};

export type ActivityPage = { items: ActivityEvent[]; page: number; hasNext: boolean };
