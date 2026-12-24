package com.foodlogistics.outbound.picking;

import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Clock;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// 목록을 읽은 뒤 잠그기 전에 묶음에서 빠진 작업은 건드리지 않는지 확인한다.
class PickingWaveServiceTest {

    private final PickingWaveRepository waveRepository = mock(PickingWaveRepository.class);
    private final PickingRepository pickingRepository = mock(PickingRepository.class);
    private final PickingService pickingService = mock(PickingService.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final PickingWaveService service = new PickingWaveService(waveRepository, pickingRepository,
            pickingService, userRepository, mock(ApplicationEventPublisher.class), Clock.systemUTC());

    @Test
    void 잠그는_사이_묶음에서_빠진_작업은_시작하지_않는다() {
        PickingTask removed = mock(PickingTask.class);
        when(pickingRepository.findIdsByWaveId(1L, 10L)).thenReturn(List.of(5L));
        when(pickingService.findTaskForUpdate(10L, 5L)).thenReturn(removed);
        when(waveRepository.findForUpdate(1L, 10L)).thenReturn(Optional.of(mock(PickingWave.class)));
        when(userRepository.findById(any())).thenReturn(Optional.of(mock(User.class)));

        service.start(10L, 20L, 1L);

        verify(pickingService, never()).startTask(10L, 20L, 5L);
    }
}
