# System administrator

You set up the factory in Workix and decide who may do what.

## Set up a new factory

Do it in this order, because each step needs the one before.

1. **Organization**: the time zone, the currency, the working calendar and the hourly costs. Every figure in Workix is calculated from these.
2. **Departments**: who owns the machines. A department can have its own downtime cost.
3. **Locations**: sites, in them areas, in them production lines.
4. **Equipment**: first **Categories**, then the machines with **New equipment**. Take care with **Criticality**: it decides how urgent every repair of this machine is.
5. **Users**: everybody who works with Workix.
6. **Maintenance teams**, if you want to group the technicians.

## Add a user

1. Choose **Users**, then **New user**.
2. Enter the name, the email and an initial password of at least 12 characters.
3. Choose one or more roles. A person with several roles may do everything that any of them allows.

Give everybody their own account. Workix writes down who did what, and that only helps if nobody shares a login.

When somebody leaves, choose **Deactivate**. They cannot log in any more, and everything they did stays.

| Role                   | For the person who                             |
| ---------------------- | ---------------------------------------------- |
| System Administrator   | sets up Workix and manages the users           |
| Factory Manager        | watches the figures and approves purchases     |
| Maintenance Manager    | plans, assigns and checks the maintenance work |
| Maintenance Technician | does the maintenance work                      |
| Inventory Manager      | runs the store and orders parts                |
| Production Supervisor  | reports breakdowns and downtime                |

## Change what a role may do

1. Choose **Roles**, open a role and choose **Edit role**.
2. Tick what it may do and save. Its users notice it within 15 minutes.

With **New role** you make your own, for example for a shift leader. Workix makes sure that at least one person can always manage the users and one the roles.

## Settings that change how Workix decides

Under **Organization**, tab **Settings**:

| Setting                   | What it changes                                                                                          |
| ------------------------- | -------------------------------------------------------------------------------------------------------- |
| Priority weights          | How much the machine, the damage, the production, the safety and the date count. Together they must be 1 |
| Repeat failures           | How many failures of one kind, in how many days, open an investigation                                   |
| Preventive maintenance    | How early a work order is created and when it counts as overdue                                          |
| Recommendation thresholds | When Workix recommends something                                                                         |

Change one at a time and agree on it with the maintenance manager first.

## Who did what

**Audit log** shows every login, every refused login and every change. The tiles filter it.

| You see                            | It may mean                                                                   |
| ---------------------------------- | ----------------------------------------------------------------------------- |
| Many refused logins for one person | A forgotten password, or somebody who guesses it                              |
| Refused actions                    | A missing permission, or somebody who tries things                            |
| **Session token reused**           | A session was copied. Workix has ended it. Ask the person whether it was them |

## A machine leaves the factory

Open it and choose **Retire**. It keeps its history, gets no new work and its maintenance plans are paused. This cannot be undone, so use **Change status** for a machine that only stands still.
