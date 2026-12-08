import type { ReactNode } from "react";
import { Group, Text } from "@mantine/core";
import type { LucideIcon } from "lucide-react";

type SettingsCardTitleProps = {
  icon?: LucideIcon;
  tone?: "default" | "danger";
  children: ReactNode;
};

/**
 * Uppercase heading of a settings card, with an optional icon.
 */
export function SettingsCardTitle({
  icon: Icon,
  tone = "default",
  children,
}: SettingsCardTitleProps) {
  const color =
    tone === "danger" ? "var(--bl-danger-text)" : "var(--bl-primary-text)";
  const text = (
    <Text
      size="sm"
      fw={600}
      tt="uppercase"
      c={color}
      style={{ letterSpacing: "0.08em" }}
    >
      {children}
    </Text>
  );

  if (!Icon) return text;

  return (
    <Group gap="xs">
      <Icon size={16} color={color} />
      {text}
    </Group>
  );
}
