package com.workix.workorder.internal.domain;

import com.workix.workorder.WorkOrderFigures.CompletedOrder;
import com.workix.workorder.WorkOrderFigures.DueOrder;
import com.workix.workorder.WorkOrderPriority;
import com.workix.workorder.WorkOrderStatus;
import com.workix.workorder.WorkOrderType;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The queries behind {@link com.workix.workorder.WorkOrderFigures}. */
public interface WorkOrderFiguresRepository extends Repository<WorkOrder, UUID> {

    @Query("""
            select w.priority as priority, count(w) as count from WorkOrder w
            where w.status in :statuses group by w.priority""")
    List<PriorityCount> countByPriority(@Param("statuses") Collection<WorkOrderStatus> statuses);

    @Query("""
            select w.equipmentId as equipmentId, count(w) as count from WorkOrder w
            where w.status in :statuses group by w.equipmentId""")
    List<EquipmentCount> countByEquipment(@Param("statuses") Collection<WorkOrderStatus> statuses);

    @Query("""
            select new com.workix.workorder.internal.domain.WorkOrderFiguresRepository$DueRow(w.equipmentId,
                   new com.workix.workorder.WorkOrderFigures$DueOrder(w.id, w.dueDate, w.completedAt))
            from WorkOrder w
            where w.type = com.workix.workorder.WorkOrderType.PREVENTIVE
              and w.status <> com.workix.workorder.WorkOrderStatus.CANCELLED
              and w.dueDate between :from and :to
            order by w.dueDate, w.number""")
    List<DueRow> findPreventiveDue(@Param("from") LocalDate from, @Param("to") LocalDate to);

    /**
     * One row for each entry of hours, so an order can come more than once. Adding them up here is faster: the
     * database would sort tens of thousands of orders for it.
     *
     * @param equipmentId ignored when {@code anyEquipment}, but never {@code null}
     */
    @Query("""
            select new com.workix.workorder.WorkOrderFigures$CompletedOrder(w.id, w.equipmentId,
                   coalesce(l.hours, 0bd))
            from WorkOrder w left join w.labor l
            where w.completedAt >= :from and w.completedAt < :to
              and (:anyEquipment = true or w.equipmentId = :equipmentId)""")
    List<CompletedOrder> findCompleted(@Param("from") Instant from, @Param("to") Instant to,
            @Param("anyEquipment") boolean anyEquipment, @Param("equipmentId") UUID equipmentId);

    @Query("""
            select w.id as id, w.number as number, w.title as title, w.type as type, w.status as status,
                   w.equipmentId as equipmentId, w.completedAt as completedAt,
                   (select sum(l.hours) from WorkOrderLabor l where l.workOrder = w) as laborHours
            from WorkOrder w where w.id = :id""")
    Optional<LaborRow> findLabor(@Param("id") UUID id);

    @Query("""
            select w.equipmentId from WorkOrder w
            where w.type = com.workix.workorder.WorkOrderType.CORRECTIVE
              and w.status <> com.workix.workorder.WorkOrderStatus.CANCELLED and w.createdAt >= :since
            group by w.equipmentId having count(w) >= :count""")
    List<UUID> findEquipmentWithCorrectiveOrders(@Param("count") long count, @Param("since") Instant since);

    @Query("""
            select w.id as id, w.number as number, w.title as title, w.createdAt as createdAt from WorkOrder w
            where w.equipmentId = :equipmentId and w.type = com.workix.workorder.WorkOrderType.CORRECTIVE
              and w.status <> com.workix.workorder.WorkOrderStatus.CANCELLED
              and w.createdAt >= :from and w.createdAt < :to
            order by w.createdAt desc, w.number desc""")
    List<CorrectiveRow> findCorrective(@Param("equipmentId") UUID equipmentId, @Param("from") Instant from,
            @Param("to") Instant to);

    interface CorrectiveRow {

        UUID getId();

        long getNumber();

        String getTitle();

        Instant getCreatedAt();
    }

    interface PriorityCount {

        WorkOrderPriority getPriority();

        long getCount();
    }

    interface EquipmentCount {

        UUID getEquipmentId();

        long getCount();
    }

    record DueRow(UUID equipmentId, DueOrder order) {
    }

    interface LaborRow {

        UUID getId();

        long getNumber();

        String getTitle();

        WorkOrderType getType();

        WorkOrderStatus getStatus();

        UUID getEquipmentId();

        Instant getCompletedAt();

        /** {@code null} when nobody recorded hours. */
        BigDecimal getLaborHours();
    }
}
