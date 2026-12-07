package com.atamanahmet.beamlink.nexus.service;

import com.atamanahmet.beamlink.common.domain.enums.GroupTransferStatus;
import com.atamanahmet.beamlink.nexus.domain.FileTransfer;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GroupTransferAsyncSenderTest {

    private final TransferSender transferSender = mock(TransferSender.class);
    private final GroupTransferService groupService = mock(GroupTransferService.class);
    private final GroupTransferAsyncSender sender = new GroupTransferAsyncSender(transferSender);
    private final UUID groupId = UUID.randomUUID();
    private final GroupTransferContext ctx =
            new GroupTransferContext(groupId, "10.0.0.2", 9000, groupService);

    @Test
    void shouldIgnoreSecondLoopWhileFirstIsSending() {
        givenOneQueuedFile();
        doAnswer(invocation -> {
            sender.sendAsync(ctx);
            return null;
        }).doReturn(null).when(transferSender).sendBlocking(any(), any(), anyInt());

        sender.sendAsync(ctx);

        verify(transferSender, times(1)).sendBlocking(any(), any(), anyInt());
    }

    @Test
    void shouldAllowNewLoopAfterFirstOneFailed() {
        givenOneQueuedFile();
        doThrow(new IllegalStateException("rollup"))
                .doNothing()
                .when(groupService).applyChildStatusRollup(groupId);

        assertThatThrownBy(() -> sender.sendAsync(ctx)).isInstanceOf(IllegalStateException.class);
        sender.sendAsync(ctx);

        verify(transferSender, times(2)).sendBlocking(any(), any(), anyInt());
    }

    private void givenOneQueuedFile() {
        FileTransfer file = FileTransfer.initiate(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "a.bin", "a.bin", 1L);
        when(groupService.getOrderedQueue(groupId)).thenReturn(List.of(file));
        when(groupService.getStatus(groupId)).thenReturn(GroupTransferStatus.ACTIVE);
    }
}
