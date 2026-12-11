import { Outlet } from "react-router";
import { FirstRunHost, IncomingRequestHost } from "@beamlink/features";
import { settingsApi } from "./api/settingsApi";
import {
  incomingRequestApi,
  receiveConfirmationApi,
} from "./api/incomingRequestApi";
import { peersApi, transferApi } from "./api/transferApi";

/**
 * Authenticated layout. Renders only under RequireAuth.
 */
export function AuthenticatedShell() {
  return (
    <>
      <IncomingRequestHost
        incomingApi={incomingRequestApi}
        transferApi={transferApi}
        peersApi={peersApi}
      />
      <Outlet />
      <FirstRunHost
        settingsApi={settingsApi}
        includeResumePolicy
        receiveConfirmationApi={receiveConfirmationApi}
      />
    </>
  );
}
