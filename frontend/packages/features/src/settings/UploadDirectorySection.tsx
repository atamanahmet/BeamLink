import { Button, Code, Group, Loader, Stack, Text } from "@mantine/core";
import { FolderOpen } from "lucide-react";
import type { UploadDirState } from "./types.ts";
import { StatusMessage } from "./StatusMessage.tsx";
import { SettingsCard } from "./SettingsCard.tsx";
import { SettingsCardTitle } from "./SettingsCardTitle.tsx";

type UploadDirectorySectionProps = {
  uploadDir: UploadDirState;
  onOpenFolder: () => void;
  onBrowse: () => void;
};

/**
 * Upload directory path display, open and browse actions.
 */
export function UploadDirectorySection({
  uploadDir,
  onOpenFolder,
  onBrowse,
}: UploadDirectorySectionProps) {
  return (
    <SettingsCard>
      <Stack gap="md">
        <SettingsCardTitle icon={FolderOpen}>
          Upload Directory
        </SettingsCardTitle>

        <Button variant="light" color="brand" onClick={onOpenFolder} w="fit-content">
          Open
        </Button>

        <Stack gap="sm">
          <Group gap="xs" wrap="nowrap">
            <Code
              style={{
                flex: 1,
                overflow: "hidden",
                textOverflow: "ellipsis",
                whiteSpace: "nowrap",
                backgroundColor: "var(--bl-background)",
                color: "var(--bl-text-primary)",
              }}
            >
              {uploadDir.current || "-"}
            </Code>
            <Button
              variant="light"
              color="brand"
              leftSection={<FolderOpen size={14} />}
              onClick={onBrowse}
            >
              Browse
            </Button>
          </Group>

          {uploadDir.save === "saving" ? (
            <Group gap="xs">
              <Loader size={16} color="brand" type="dots" />
              <Text size="sm" c="var(--bl-primary-text)">
                Saving...
              </Text>
            </Group>
          ) : null}
          {uploadDir.save === "success" ? (
            <StatusMessage type="success" message="Upload directory updated." />
          ) : null}
          {uploadDir.error ? (
            <StatusMessage
              type="error"
              message={uploadDir.error}
              correlationId={uploadDir.correlationId}
            />
          ) : null}
        </Stack>
      </Stack>
    </SettingsCard>
  );
}
