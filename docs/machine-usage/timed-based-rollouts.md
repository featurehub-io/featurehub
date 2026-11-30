There is a need to add time based rollout updates to featurehub.

What this means is that based on some definitions by the user, strategies will change in a known way, causing those
strategies to mutate without user intervention, thus creating new versions triggering downstream updates.

We want the user to be able to define (I will call this a strategy mutation):

- a name indicating what its for
- an optional description
- if the change is active (this can change to false while the system is actively rolling out changes, in which case it should stop, but keep checking for the interval until it has expired)
- when (timestamp) strategy change starts
- when (timestamp) ends (optional, if not specified then the whole change happens at once)
- a list of strategy mutations that can occur at time intervals during the active period. Each mutation reflects changes to a single strategy but a single timeslot can affect multiple strategies. Each point in the time period can affect:
  * the attributes that will change
  * the percentage that will change
  * the percentage attributes that might change 
- the ability to change the default value being served at the end of the time period and one or more strategies being removed (including disconnecting from application, portfolio or feature group strategies) 

If a mutation re-actives, the user should be asked if they want to shift the time period to maintain the same window (e.g. if it was from 1-2pm and they stop at 1:20pm, if they restart at 1:40pm do they want the rollout window to finish at 2:20pm).

This should allow for:
- percentage rollouts (e.g. 0-100% over a period of an hour in 10 minute intervals with the ability to pause the rollout)
- the people included in a custom attribute to increase over a period of days
- the countries covered to increase over a period of days, and at the end of the period the strategy deleted and the default value changed to serve everyone 

IMPORTANT: time boundaries will be to the minute, not the second. The implementation will be polling the database once a minute for things it needs to mutate.

The decision to modify a strategy's values is separate from the strategy itself. In the code base and APIs we will call this the StrategyMutator. These should appear in the UI as Time-based Strategy Variants. 

StrategyMutations should be allowed for all strategies affecting a feature value - including application, portfolio and feature groups. They should probably not be stored on the feature value as that would cause a version bump where nothing has actually changed. They should be stored in a separate table, with each feature value having many possible mutation actions.

We also need an environment level version of the same, where a user can specify the same effect but mutations across multiple features in the environment. The user should be able to pick the features they want to include, and put rules against each feature's strategies.  What would be stored in against a environment keyed table for strategy mutators and what would be stored in the feature value mutation table is undecided.

Further decisions:
- people would want to copy a mutator from one feature value to another, reuse mutators, copy mutators from one environment to another. Names of strategies are not unique, but comparisons could be done.

The UI:
- a new UI would need to be built to surface all of this

The database:
- would need to make sure that everything is always consistent. If people delete strategies, they get removed from the rollout. If people change a strategy so what it would rollout is not possible, 
they get warned but allow it and remove the necessary updates (e.g. if the country was removed from a strategy and it was time based changing the countries). 

The scheduler: use the database as the queue

1. A table such as fh_scheduled_change with the feature value id, the value version it was created against, and fire_at, indexed on fire_at. MR rewrites a feature value's rows in the same transaction as any save of that value. The schedule can then never drift from the strategies, and nothing has to watch for changes. A migration backfills rows for existing values.
2. Every MR instance polls each minute for fire_at <= now, in a small batch. This runs in parallel across instances with no owner, which suits SaaS.
3. Each row is claimed with a conditional update: UPDATE ... SET claimed_by=?, claimed_at=now WHERE id=? AND claimed_by IS NULL. The instance that gets a row count of 1 runs it, and everyone else skips it. This works on every database you support. Ebean's forUpdateSkipLocked() would also work, but its support varies across H2, MySQL and SQL Server.
4. The update itself uses optimistic locking against the stored version. If someone has edited the value since, that save already replaced the schedule row, so a stale row just gets dropped.
5. A claim that dies (the instance crashes after claiming) is retried after a timeout, for example when claimed_at is more than 5 minutes old.

Within each instance, a small executor pool gives you the parallel updates. No sorted list in memory, no Lease and no lock setting are needed, which also leaves less for self-hosted users to configure. This fits the timing you accepted: triggered within 60 seconds, actioned within about 120.
