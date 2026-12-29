# Documentation

## For people who use Workix

One short guide per job. They are also in Workix itself: choose the question mark at the top right.

| Guide | For |
| --- | --- |
| [First steps](../frontend/src/help/guides/getting-started.md) | Everybody |
| [Production supervisor](../frontend/src/help/guides/production-supervisor.md) | Reports breakdowns, follows downtime |
| [Maintenance technician](../frontend/src/help/guides/technician.md) | Does the work |
| [Maintenance manager](../frontend/src/help/guides/maintenance-manager.md) | Plans and checks the work, finds causes |
| [Inventory manager](../frontend/src/help/guides/inventory-manager.md) | Looks after parts and purchases |
| [Factory manager](../frontend/src/help/guides/factory-manager.md) | Decides on costs, reads the figures |
| [Administrator](../frontend/src/help/guides/administrator.md) | Sets up the organization and its people |

## For people who build and run Workix

| Page | Answers |
| --- | --- |
| [Architecture](architecture.md) | What are the parts, how do they work together, and why is it built this way? |
| [Setup](../README.md#run-locally) | How do I run and test it on my computer? |
| [Conventions](../README.md#backend-conventions) | What does my code have to look like, module by module? |
| [Deployment](../deploy/README.md) | How does a version get to the server, and how do I go back? |
| [Operations](operations.md) | Something is wrong, or has to be looked after: what do I do? |
| [Access matrix](access-matrix.md) | Which role may do what? |
| [Browser tests](../frontend/e2e/README.md), [speed test](../performance/README.md) | How is the whole system tested? |
| [Acceptance test](acceptance-test.md) | How do real users try out the five critical flows? |

The API describes itself: start the backend and open http://localhost:8080/swagger-ui.html.
