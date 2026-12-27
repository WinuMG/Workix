package com.workix.maintenance.internal.domain;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MaintenanceScheduleRepository extends JpaRepository<MaintenanceSchedule, UUID>,
        JpaSpecificationExecutor<MaintenanceSchedule> {

    /** Loads and locks a schedule, so work orders for it are created one at a time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from MaintenanceSchedule s where s.id = :id")
    Optional<MaintenanceSchedule> findLockedById(@Param("id") UUID id);

    /**
     * Active schedules due on or before {@code horizon}: the candidates for a work order today (the lead time is at
     * most 365 days).
     */
    @Query("select s.id from MaintenanceSchedule s where s.active = true and s.nextDueDate <= :horizon "
            + "order by s.nextDueDate, s.id")
    List<UUID> findActiveDueOnOrBefore(@Param("horizon") LocalDate horizon);

    /** Active schedules due on or before {@code date}, soonest first: the upcoming and overdue list. */
    Page<MaintenanceSchedule> findByActiveTrueAndNextDueDateLessThanEqual(LocalDate date, Pageable pageable);

    /** Active schedules that were due before {@code date}. */
    List<MaintenanceSchedule> findByActiveTrueAndNextDueDateLessThan(LocalDate date);

    /** Active schedules by operating hours, whose expected due date follows the meter readings. */
    @Query("select s.id from MaintenanceSchedule s where s.active = true "
            + "and s.intervalUnit = com.workix.maintenance.IntervalUnit.HOURS "
            + "and (:equipmentId is null or s.equipmentId = :equipmentId) order by s.id")
    List<UUID> findActiveByOperatingHours(@Param("equipmentId") UUID equipmentId);

    List<MaintenanceSchedule> findByEquipmentIdAndActiveTrue(UUID equipmentId);

    Optional<MaintenanceSchedule> findByCurrentWorkOrderId(UUID workOrderId);
}
