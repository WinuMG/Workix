# Acceptance test

Real users try out the five critical flows and decide whether Workix is ready for their factory. Plan half a day, and one evening before it for the preparation.

**State:** the five flows pass in the [automated browser tests](../frontend/e2e/README.md). The test with real users has not taken place yet. Its results belong in the [last section](#results).

## Prepare

1. **Find the testers.** One person per role, who does that job in real life. The same person may play two roles, but nobody can approve their own purchase request.

   | Role | Takes part in flow | Device |
   | --- | --- | --- |
   | Production supervisor | 1, 4 | Tablet |
   | Maintenance technician | 1, 2, 3, 4 | Tablet |
   | Maintenance manager | 1, 2, 3, 4 | Computer |
   | Inventory manager | 3, 5 | Computer |
   | Factory manager | 5 | Computer |

2. **Use the staging server**, with the version that is to be released. It never sends an email to real people. Its emails are read as described in [Deployment](../deploy/README.md).
3. **Register a new organization** for the test and set its time zone. As its administrator, create a user for each tester and one machine that everybody knows.
4. **Enter a supplier and two parts** as the inventory manager:

   | Part | Critical | Minimum | Maximum | In stock |
   | --- | --- | --- | --- | --- |
   | Pump seal 40 mm | No | 2 | 20 | 10 |
   | Main hydraulic pump | Yes | 2 | 5 | 3 |

5. **The day before, do step 1 of flow 2.** Workix creates preventive work orders at night.

## Hold the test

- Give the testers the task, not the way to it. Where they look for something is the most useful thing you learn.
- One person watches and writes. Do not help for two minutes; if you have to help after that, write it down as a problem.
- Tick a step only if what is in the column "Expected" really happened.
- At the end ask each tester: What was unclear? What was slower than today? Would you use it tomorrow?

### 1. From a breakdown to a repaired machine

| Step | Who | Task | Expected | OK |
| --- | --- | --- | --- | --- |
| 1 | Production supervisor | The machine has stopped: it knocks loudly and loses oil. Report it. The function is partly lost, one line stands still, an injury is unlikely. | A repair work order with a number was created. It took less than two minutes. | ☐ |
| 2 | Maintenance manager | Find the new order. Why does it have this priority? Give it to the technician. | A message about the breakdown was in the bell. The priority is explained. The order is assigned. | ☐ |
| 3 | Maintenance technician | Find your new job, start it, and finish it with a note on what you did. | The job was in the bell and in the list. The order is completed. | ☐ |
| 4 | Maintenance manager | Check the work and close the order. | The order is closed and the breakdown too. | ☐ |
| 5 | Production supervisor | How long did the machine stand still? | The downtime is found and is right. | ☐ |

### 2. Maintenance that plans itself

| Step | Who | Task | Expected | OK |
| --- | --- | --- | --- | --- |
| 1 | Maintenance manager | The day before: plan a monthly lubrication of the machine, due in three days, with two tasks. | The schedule shows the next due date. | ☐ |
| 2 | Maintenance manager | On the day of the test: is the work order there? Give it to the technician. | Workix created it at night, with both tasks. | ☐ |
| 3 | Maintenance technician | Do the job. Try to finish it before both tasks are done. | Workix says what is missing. With both tasks done, the order is completed. | ☐ |
| 4 | Maintenance manager | Close the order. When is the next lubrication? | The next due date is one month later. | ☐ |

### 3. Parts for a repair

| Step | Who | Task | Expected | OK |
| --- | --- | --- | --- | --- |
| 1 | Maintenance manager | Create a work order to replace the pump seals, assign the technician and reserve four seals. | Four seals are reserved. | ☐ |
| 2 | Inventory manager | How many seals can still be promised to others? | 10 on hand, 4 reserved, 6 available. | ☐ |
| 3 | Maintenance technician | Start the job. Take three seals and bring one back. | The order shows three issued and one returned. | ☐ |
| 4 | Maintenance technician, then maintenance manager | Finish the job and close the order. | "Parts used" was already filled in with two seals. | ☐ |
| 5 | Inventory manager | Compare the stock with the shelf. | 8 on hand, 0 reserved, 8 available. | ☐ |

### 4. Find a cause and remove it

| Step | Who | Task | Expected | OK |
| --- | --- | --- | --- | --- |
| 1 | Production supervisor | Report a serious breakdown: the machine is badly damaged. | The breakdown is reported. | ☐ |
| 2 | Maintenance manager | Find the investigation that belongs to it and give it to the technician. | Workix opened it by itself and says why. | ☐ |
| 3 | Maintenance technician | Ask "why" until the root cause is clear, plan an action that removes it, do it, and complete the investigation. | The root cause and the finished action are shown. | ☐ |
| 4 | Maintenance manager | Did the action work? Record it. | The action is verified. | ☐ |

### 5. From a recommendation to a purchase

| Step | Who | Task | Expected | OK |
| --- | --- | --- | --- | --- |
| 1 | Inventory manager | You count the main hydraulic pumps: only one is there. Correct the stock. | One on hand. | ☐ |
| 2 | Inventory manager | What does Workix recommend, and why? Accept it. | It recommends to reorder, with the figures. A purchase request for four pumps is ready. | ☐ |
| 3 | Inventory manager | Choose the supplier and send the request for approval. Try to approve it yourself. | It is submitted. You cannot approve your own request. | ☐ |
| 4 | Factory manager | Decide about the request. | It was found without help. It is approved. | ☐ |
| 5 | Inventory manager | Record that the pumps are ordered. Then two of them arrive: take them into stock. | Three on hand, two still to come. | ☐ |

## Write down problems

One line per problem, also for small ones.

| No. | Flow and step | Who | What happened, what was expected | Priority | Fixed in | Tested again by |
| --- | --- | --- | --- | --- | --- | --- |
| | | | | | | |

| Priority | Means | What happens |
| --- | --- | --- |
| **High** | A flow cannot be finished without help, a figure is wrong, something is lost, or somebody sees or does what their role may not | Fixed before the release. The same tester repeats the whole flow |
| Medium | The flow works, but people hesitate, make a mistake or need a detour | Planned for the next version |
| Low | A wish, or a matter of taste | Collected |

Add an automated test for every problem of high priority, so that it does not come back.

## Results

Workix is accepted when all steps of all five flows are ticked and no problem of high priority is open.

| Flow | Date | Version | Testers | Problems (high / medium / low) | Accepted by |
| --- | --- | --- | --- | --- | --- |
| 1. From a breakdown to a repaired machine | | | | | |
| 2. Maintenance that plans itself | | | | | |
| 3. Parts for a repair | | | | | |
| 4. Find a cause and remove it | | | | | |
| 5. From a recommendation to a purchase | | | | | |
