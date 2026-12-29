# Inventory manager

You keep the store right: what is there, what is taken and what must be ordered.

## Find a part

Choose **Inventory** and search by number, name, category or shelf. The tile **Low on stock** shows what needs ordering.

| Word      | Meaning                                                             |
| --------- | ------------------------------------------------------------------- |
| On hand   | Lies on the shelf                                                   |
| Reserved  | Lies on the shelf, but is promised to a work order                  |
| Available | On hand without what is reserved. This is what anyone else can take |
| On order  | Ordered and not delivered yet                                       |

## Register a part

1. Choose **New part** and enter its number, name and unit.
2. Enter the **Minimum stock**. When less is available, the part is low on stock and you are told.
3. Enter the **Maximum stock**, so Workix can suggest how much to order.
4. Switch on **Critical spare** if a machine stands still without it. Workix then recommends an order as soon as it runs low.

## Receive, count and correct

| What happened                         | What to do on the page of the part                                                         |
| ------------------------------------- | ------------------------------------------------------------------------------------------ |
| A delivery without a purchase request | **Receive stock**, with the quantity and what it cost                                      |
| You counted the shelf                 | **Adjust**, **Counted quantity**, and enter what is there. Workix works out the difference |
| Something was damaged, lost or found  | **Adjust**, **Add** or **Remove**, and choose the reason                                   |

You cannot remove what is reserved for a work order. Ask the technician or the maintenance manager to release it first.

Every change is kept under **Stock movements** and cannot be deleted. Correct a mistake with a second adjustment.

Technicians take parts for their work orders themselves. The stock changes by itself.

## Order parts

1. Choose **Purchase requests**, then **New purchase request**.
2. **Add low-stock parts** fills in everything that runs low, with a suggested quantity. Change or remove what you do not want.
3. Choose the supplier, say why and choose **Submit for approval**.
4. When it is approved, order the parts from the supplier and choose **Mark as ordered**.
5. When they arrive, choose **Receive goods**, check the quantities and prices, and choose **Receive into stock**. A delivery in parts is fine: receive the rest later.
6. Choose **Close** at the end. If the rest will never arrive, say so there.

Nobody can approve a request they made themselves.

## Recommendations

When a critical spare runs low, you find it under **Recommendations**. **Accept** prepares the purchase request with the missing quantity. You only have to check and submit it.

## Suppliers

**Suppliers** lists whom you buy from and whom to call. **Deactivate** one you do not use any more: old orders keep its name.
