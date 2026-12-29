### The cockpit's workers follow what the adapter is told for the workflow module, and nothing narrower

The Camunda 8 adapter reads every setting of a worker at four levels since its 2.1: the adapter, a
workflow module, a workflow and a task. The workers of this extension read the adapter level only, and
`job-timeout` at the workflow module.

**They read the workflow module now, for every setting.** `max-jobs-active`, `poll-interval`,
`request-timeout`, `stream-enabled`, `stream-timeout`, `stream-inactivity-timeout`, `job-lease` and `name`
come from `Camunda8ClientFactory#getWorkerSettingsResolver`, asked without a process and without a task.
`job-timeout` was asked that way already. A value of the adapter level stays on the client, so an
environment variable can still overrule it, as before.

**A value for a workflow or a task does not reach them.** Such a value is written for a method of the
application. `max-jobs-active: 1` is for a method which takes minutes. A report about the same user task
takes a moment. With the same limit it would queue, and the user task would appear in the cockpit late.
A service task has no listener of the cockpit at all, so its settings were never a question.

**So no two values can meet within one workflow module.** All processes of a module which use the same form share one worker of
this extension. The adapter has one for the same form as well, and it ends the start where two processes
want different settings for it. That is one message for one mistake. This extension never sees the pair.

Two workflow modules are another matter. If both use the same form without a prefix and in the same
tenant, their job type is the same string, and each module opens a worker of its own for it. Then both
need the same `job-lease`, or one starves the other. Before, the lease came from the adapter id and could
not differ. The adapter compares within one module as well. Such modules take each other's jobs anyway,
so they need a prefix or a tenant of their own, and nothing here checks for them.

**The lease** follows the workflow module too. The job types of this extension are its own, so its
workers cannot starve a worker of the adapter, whatever is written for a task. What decision 13 says about
a second application with the same models holds as before: both need the same configuration.

**The adapter opens the workers and counts them.** `Camunda8Workers#open` was not used, so the adapter did
not know these workers. They take connections of the same client. The warning about too few connections
and the check of the shutdown grace now see them. An application close to the limit may get that warning
for the first time.

**The name** is the adapter's `name` or the worker id of the instance. Without both it stays
`vanillabp-businesscockpit-<adapter id>-<job type>`.

The adapter's changes are not released yet, so the lines read its snapshots until then (decision 35).

The tests are in `Camunda8CockpitWorkerOptionsTest`.
