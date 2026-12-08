import type { ReactNode } from "react";
import { Paper } from "@mantine/core";

type SettingsCardProps = {
  tone?: "default" | "danger";
  children: ReactNode;
};

/**
 * Bordered card shell used by settings sections.
 */
export function SettingsCard({
  tone = "default",
  children,
}: SettingsCardProps) {
  return (
    <Paper
      withBorder
      p="lg"
      radius="md"
      style={{
        backgroundColor: "var(--bl-surface)",
        borderColor:
          tone === "danger" ? "var(--bl-danger)" : "var(--bl-border)",
      }}
    >
      {children}
    </Paper>
  );
}
