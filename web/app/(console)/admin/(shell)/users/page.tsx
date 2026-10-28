import type { Metadata } from "next";
import { UsersPage } from "@/features/admin/users";

export const metadata: Metadata = { title: "유저" };

export default function Page({ searchParams }: PageProps<"/admin/users">) {
  return <UsersPage searchParams={searchParams} />;
}
