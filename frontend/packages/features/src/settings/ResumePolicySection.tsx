import { Button, Group, Loader, Select, Stack, Text } from "@mantine/core";
import { Shield } from "lucide-react";
import type { ResumePolicyState } from "./types.ts";
import { StatusMessage } from "./StatusMessage.tsx";
import { SettingsCard } from "./SettingsCard.tsx";
import { SettingsCardTitle } from "./SettingsCardTitle.tsx";

type ResumePolicySectionProps = {
  resumePolicy: ResumePolicyState;
  onChangeValue: (value: "OWNER_ONLY" | "ANYONE") => void;
  onSave?: () => void;
  showSave?: boolean;
};

/**
 * Who may resume a paused transfer.
 */
export function ResumePolicySection({
  resumePolicy,
  onChangeValue,
  onSave,
  showSave = true,
}: ResumePolicySectionProps) {
  return (
    <SettingsCard>
      <Stack gap="md">
        <SettingsCardTitle icon={Shield}>
          Resume Policy
        </SettingsCardTitle>

        <Text size="xs" c="var(--bl-text-muted)">
          Who can resume a paused transfer?
        </Text>

        <Group gap="xs">
          <Select
            value={resumePolicy.value}
            onChange={(val) => {
              if (val === "OWNER_ONLY" || val === "ANYONE") onChangeValue(val);
            }}
            data={[
              {
                value: "OWNER_ONLY",
                label: "Only the sender (recommended)",
              },
              { value: "ANYONE", label: "Both sides" },
            ]}
            w={280}
            allowDeselect={false}
            disabled={resumePolicy.value === null}
          />
          {showSave && onSave ? (
            <Button
              onClick={onSave}
              disabled={
                resumePolicy.value === null || resumePolicy.save === "saving"
              }
              leftSection={
                resumePolicy.save === "saving" ? (
                  <Loader size={16} color="white" type="dots" />
                ) : undefined
              }
            >
              {resumePolicy.save === "saving" ? "Saving..." : "Save"}
            </Button>
          ) : null}
        </Group>

        {showSave && resumePolicy.save === "success" ? (
          <StatusMessage type="success" message="Resume policy updated." />
        ) : null}
        {resumePolicy.error ? (
          <StatusMessage
            type="error"
            message={resumePolicy.error}
            correlationId={resumePolicy.correlationId}
          />
        ) : null}
      </Stack>
    </SettingsCard>
  );
}
