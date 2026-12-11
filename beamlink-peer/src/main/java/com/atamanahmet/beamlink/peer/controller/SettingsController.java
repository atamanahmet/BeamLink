package com.atamanahmet.beamlink.peer.controller;

import com.atamanahmet.beamlink.peer.service.ReceiveConfirmationStore;
import com.atamanahmet.beamlink.peer.config.DeviceConfig;
import com.atamanahmet.beamlink.peer.domain.enums.SettingKey;
import com.atamanahmet.beamlink.common.exception.InvalidRequestException;
import com.atamanahmet.beamlink.common.exception.TransferProtocolException;
import com.atamanahmet.beamlink.common.net.LanIpv4Addresses;
import com.atamanahmet.beamlink.common.domain.enums.ResumePolicyMode;
import com.atamanahmet.beamlink.common.service.ResumePolicy;
import com.atamanahmet.beamlink.peer.service.DeviceResumePolicyStore;
import com.atamanahmet.beamlink.peer.service.DiskReserveProvider;
import com.atamanahmet.beamlink.peer.service.SettingsService;
import com.atamanahmet.beamlink.peer.service.TransferExpiryStore;
import com.atamanahmet.beamlink.peer.service.SpeedLimitSettingsCache;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/device/settings")
@RequiredArgsConstructor
public class SettingsController {

    private final SettingsService settingsService;
    private final TransferExpiryStore transferExpiryStore;
    private final ReceiveConfirmationStore confirmationStore;
    private final DeviceResumePolicyStore resumePolicyStore;
    private final SpeedLimitSettingsCache speedLimitSettingsCache;
    private final DiskReserveProvider diskReserveProvider;
    private final DeviceConfig deviceConfig;

    @GetMapping("/speed-cap")
    public ResponseEntity<Map<String, Object>> getSpeedCap() {
        return ResponseEntity.ok(limitBody(speedLimitSettingsCache.getFileDefaultMbps()));
    }

    @PutMapping("/speed-cap")
    public ResponseEntity<Map<String, Object>> setSpeedCap(
            @RequestBody(required = false) Map<String, Double> body) {
        Double value = readLimit(body);
        validateLimit(value);
        if (value == null) {
            settingsService.clear(SettingKey.TRANSFER_SPEED_CAP_MBPS);
            speedLimitSettingsCache.setFileDefaultMbps(null);
        } else {
            settingsService.set(SettingKey.TRANSFER_SPEED_CAP_MBPS, value);
            speedLimitSettingsCache.setFileDefaultMbps(value);
        }
        return ResponseEntity.ok(limitBody(speedLimitSettingsCache.getFileDefaultMbps()));
    }

    @GetMapping("/total-speed-limit")
    public ResponseEntity<Map<String, Object>> getTotalSpeedLimit() {
        return ResponseEntity.ok(limitBody(speedLimitSettingsCache.getTotalMbps()));
    }

    @PutMapping("/total-speed-limit")
    public ResponseEntity<Map<String, Object>> setTotalSpeedLimit(
            @RequestBody(required = false) Map<String, Double> body) {
        Double value = readLimit(body);
        validateLimit(value);
        if (value == null) {
            settingsService.clear(SettingKey.TOTAL_SPEED_LIMIT_MBPS);
            speedLimitSettingsCache.setTotalMbps(null);
        } else {
            settingsService.set(SettingKey.TOTAL_SPEED_LIMIT_MBPS, value);
            speedLimitSettingsCache.setTotalMbps(value);
        }
        return ResponseEntity.ok(limitBody(speedLimitSettingsCache.getTotalMbps()));
    }

    @GetMapping("/receive-confirmation")
    public ResponseEntity<Map<String, Boolean>> getReceiveConfirmation() {
        return ResponseEntity.ok(Map.of("required", confirmationStore.isRequired()));
    }

    @PutMapping("/receive-confirmation")
    public ResponseEntity<Map<String, Boolean>> setReceiveConfirmation(
            @RequestBody(required = false) Map<String, Boolean> body) {
        Boolean required = body == null ? null : body.get("required");
        if (required == null) {
            throw new InvalidRequestException("required must be true or false", "INVALID_SETTING");
        }
        confirmationStore.setRequired(required);
        return ResponseEntity.ok(Map.of("required", required));
    }

    @GetMapping("/resume-policy")
    public ResponseEntity<Map<String, String>> getResumePolicy() {
        return ResponseEntity.ok(Map.of("resumePolicy", resumePolicyStore.getMode().name()));
    }

    @PutMapping("/resume-policy")
    public ResponseEntity<Map<String, String>> setResumePolicy(
            @RequestBody(required = false) Map<String, String> body) {
        ResumePolicyMode mode = ResumePolicy.require(body == null ? null : body.get("resumePolicy"));
        resumePolicyStore.setMode(mode);
        return ResponseEntity.ok(Map.of("resumePolicy", mode.name()));
    }

    /**
     * LAN IPv4 list and TLS port for the UI copy lines.
     */
    @GetMapping("/lan-addresses")
    public ResponseEntity<Map<String, Object>> getLanAddresses() {
        List<String> addresses = LanIpv4Addresses.list();
        return ResponseEntity.ok(Map.of(
                "addresses", addresses,
                "tlsPort", deviceConfig.getTlsPort()));
    }

    @GetMapping("/min-free-space")
    public ResponseEntity<Map<String, Object>> getMinFreeSpace() {
        return ResponseEntity.ok(Map.of("value", diskReserveProvider.getBytes()));
    }

    @PutMapping("/min-free-space")
    public ResponseEntity<Map<String, Object>> setMinFreeSpace(
            @RequestBody(required = false) Map<String, Object> body) {
        long value = readLong(body);
        settingsService.set(SettingKey.MIN_FREE_SPACE_BYTES, Long.toString(value));
        diskReserveProvider.refresh();
        return ResponseEntity.ok(Map.of("value", diskReserveProvider.getBytes()));
    }

    @GetMapping("/transfer-expiry")
    public ResponseEntity<Map<String, Integer>> getTransferExpiry() {
        return ResponseEntity.ok(Map.of(
                "runningHours", transferExpiryStore.runningHours(),
                "pausedHours", transferExpiryStore.pausedHours()));
    }

    @PutMapping("/transfer-expiry")
    public ResponseEntity<Map<String, Integer>> setTransferExpiry(
            @RequestBody Map<String, Integer> body) {
        transferExpiryStore.save(body.get("runningHours"), body.get("pausedHours"));
        return getTransferExpiry();
    }

    @GetMapping("/first-run-completed")
    public ResponseEntity<Map<String, Object>> getFirstRunCompleted() {
        return ResponseEntity.ok(Map.of(
                "value", settingsService.getBoolean(SettingKey.FIRST_RUN_COMPLETED)));
    }

    @PutMapping("/first-run-completed")
    public ResponseEntity<Map<String, Object>> setFirstRunCompleted(
            @RequestBody(required = false) Map<String, Object> body) {
        boolean value = readBoolean(body);
        settingsService.set(SettingKey.FIRST_RUN_COMPLETED, value);
        return ResponseEntity.ok(Map.of(
                "value", settingsService.getBoolean(SettingKey.FIRST_RUN_COMPLETED)));
    }

    /**
     * Reads a JSON boolean named value.
     */
    private static boolean readBoolean(Map<String, Object> body) {
        if (body == null || !body.containsKey("value") || body.get("value") == null) {
            throw new InvalidRequestException("value is required", "INVALID_SETTING");
        }
        Object raw = body.get("value");
        if (raw instanceof Boolean b) {
            return b;
        }
        throw new InvalidRequestException("value must be a boolean", "INVALID_SETTING");
    }

    /**
     * Reads a Long JSON number named value.
     */
    private static long readLong(Map<String, Object> body) {
        if (body == null || !body.containsKey("value") || body.get("value") == null) {
            throw new InvalidRequestException("value is required", "INVALID_SETTING");
        }
        Object raw = body.get("value");
        if (raw instanceof Number n) {
            long parsed = n.longValue();
            SettingKey.MIN_FREE_SPACE_BYTES.validate(Long.toString(parsed));
            return parsed;
        }
        SettingKey.MIN_FREE_SPACE_BYTES.validate(String.valueOf(raw));
        return Long.parseLong(String.valueOf(raw).trim());
    }

    private static Double readLimit(Map<String, Double> body) {
        if (body == null) {
            return null;
        }
        if (body.containsKey("limitMbps")) {
            return body.get("limitMbps");
        }
        return body.get("value");
    }

    private static void validateLimit(Double value) {
        if (value != null && value <= 0) {
            throw new TransferProtocolException(
                    "INVALID_SPEED_LIMIT",
                    "Speed limit must be null or a positive Mb/s value",
                    HttpStatus.BAD_REQUEST);
        }
    }

    private static Map<String, Object> limitBody(Double mbps) {
        Map<String, Object> body = new HashMap<>();
        body.put("limitMbps", mbps);
        body.put("value", mbps);
        return body;
    }
}
