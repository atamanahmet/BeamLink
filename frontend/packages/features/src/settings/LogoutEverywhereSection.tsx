import { Button, Stack, Text } from "@mantine/core";
import { ShieldOff } from "lucide-react";
import { SettingsCard } from "./SettingsCard.tsx";
import { SettingsCardTitle } from "./SettingsCardTitle.tsx";

type LogoutEverywhereSectionProps = {
  onLogoutAll: () => void;
};

/**
 * Revokes every admin session on this Nexus.
 */
export function LogoutEverywhereSection({
  onLogoutAll,
}: LogoutEverywhereSectionProps) {
  return (
    <SettingsCard>
      <Stack gap="md">
        <SettingsCardTitle icon={ShieldOff}>
          Sessions
        </SettingsCardTitle>
        <Text size="xs" c="var(--bl-text-muted)">
          Sign out every device that has a saved admin token for this Nexus.
        </Text>
        <Button
          color="danger"
          variant="light"
          w="fit-content"
          onClick={onLogoutAll}
        >
          Log out everywhere
        </Button>
      </Stack>
    </SettingsCard>
  );
}
