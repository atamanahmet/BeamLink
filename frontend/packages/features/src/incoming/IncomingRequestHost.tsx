import { useCallback, useEffect, useState } from "react";
import { Button, Group, Paper, Text } from "@mantine/core";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import type {
  IncomingRequest,
  IncomingRequestApi,
  PeersApi,
  TransferApi,
} from "@beamlink/core";
import { IncomingRequestDialog } from "./IncomingRequestDialog.tsx";
import { needsPopup } from "./needsPopup.ts";
import { useIncomingAlert } from "./useIncomingAlert.ts";
import { usePeersQuery } from "../hooks/usePeersQuery.ts";
import { showTransferActionError } from "../transfers/showTransferActionError.ts";

export type IncomingRequestHostProps = {
  incomingApi: IncomingRequestApi;
  transferApi: TransferApi;
  peersApi: PeersApi;
};

/**
 * Popup for new requests and a banner that stays until each one is answered.
 */
export function IncomingRequestHost({
  incomingApi,
  transferApi,
  peersApi,
}: IncomingRequestHostProps) {
  const queryClient = useQueryClient();
  const { data: requests = [], isSuccess } = useQuery({
    queryKey: ["incoming-requests"],
    queryFn: () => incomingApi.getIncoming(),
  });
  const { data: peers = [], isSuccess: peersLoaded } = usePeersQuery(peersApi, {
    enabled: requests.length > 0,
  });
  const senderName = useCallback(
    (deviceId: string) =>
      peers.find((peer) => peer.id === deviceId)?.deviceName ??
      "an unknown device",
    [peers],
  );
  useIncomingAlert(
    requests,
    senderName,
    isSuccess && (requests.length === 0 || peersLoaded),
  );
  const [postponed, setPostponed] = useState<ReadonlySet<string>>(new Set());
  const [busyId, setBusyId] = useState<string | null>(null);

  const refresh = useCallback(() => {
    void queryClient.invalidateQueries({ queryKey: ["incoming-requests"] });
    void queryClient.invalidateQueries({ queryKey: ["transfers"] });
  }, [queryClient]);

  useEffect(
    () => incomingApi.watchIncoming(refresh),
    [incomingApi, refresh],
  );

  const answer = async (
    request: IncomingRequest,
    action: TransferApi["resumeTransfer"],
    fallback: string,
  ) => {
    setBusyId(request.id);
    try {
      await action(request.id, request.type);
    } catch (err) {
      showTransferActionError(err, fallback);
    } finally {
      setBusyId(null);
      refresh();
    }
  };

  if (requests.length === 0) return null;

  return (
    <>
      <Paper
        withBorder
        p="xs"
        mx="md"
        mb="sm"
        radius="md"
        style={{
          position: "sticky",
          top: 0,
          zIndex: 100,
          backgroundColor: "var(--bl-surface)",
        }}
      >
        <Group justify="space-between" wrap="nowrap">
          <Text size="sm" fw={600} c="var(--bl-warning-text)" role="status">
            {requests.length === 1
              ? "1 transfer is waiting for your answer"
              : `${requests.length} transfers are waiting for your answer`}
          </Text>
          <Button size="xs" onClick={() => setPostponed(new Set())}>
            Review
          </Button>
        </Group>
      </Paper>
      <IncomingRequestDialog
        opened={needsPopup(requests, postponed)}
        requests={requests}
        senderName={senderName}
        busyId={busyId}
        onAccept={(request) =>
          void answer(request, transferApi.resumeTransfer, "Accept failed")
        }
        onDecline={(request) =>
          void answer(request, transferApi.cancelTransfer, "Decline failed")
        }
        onLater={() => setPostponed(new Set(requests.map((r) => r.id)))}
      />
    </>
  );
}
