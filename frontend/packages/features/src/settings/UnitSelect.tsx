import { Select, Stack } from "@mantine/core";
import { Gauge } from "lucide-react";
import { SPEED_UNITS, type SpeedUnit } from "../transfers/speedUnits.ts";
import { SettingsCard } from "./SettingsCard.tsx";
import { SettingsCardTitle } from "./SettingsCardTitle.tsx";

export type UnitSelectProps = {
  value: SpeedUnit;
  onChange: (unit: SpeedUnit) => void;
};

/**
 * Speed unit preference picker for Settings.
 */
export function UnitSelect({ value, onChange }: UnitSelectProps) {
  return (
    <SettingsCard>
      <Stack gap="md">
        <SettingsCardTitle icon={Gauge}>
          Speed Unit
        </SettingsCardTitle>

        <Select
          label="Display unit"
          value={value}
          onChange={(next) => {
            if (next != null && (SPEED_UNITS as readonly string[]).includes(next)) {
              onChange(next as SpeedUnit);
            }
          }}
          data={SPEED_UNITS.map((unit) => ({
            value: unit,
            label: unit,
          }))}
          allowDeselect={false}
        />
      </Stack>
    </SettingsCard>
  );
}
