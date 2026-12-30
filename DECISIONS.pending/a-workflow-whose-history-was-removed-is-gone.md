### A change of a workflow whose history the cluster removed ends without a report

Camunda 8 removes the history of an ended workflow after a retention time. A change of its aggregate
then finds no record, just like a change of a workflow the exporter has not written yet. The Business
Cockpit waited for ten minutes and blocked the outbox entry, and an operator could only release it.

This entry extends decision 19. The bridge now says where such a record is gone, with
`whyTheWorkflowIsGone` and `whyTheUserTaskIsGone`. The extension then ends the entry with one warning.
Decision 8 stands: a search which finds nothing is still silence, and no caller reads an end into it.

#### How the bridge knows

**The exporter is past the key.** A partition counts its keys upwards, and a key names its partition in
the bits above the lower 51. The exporter of a partition writes in the order of the engine. So if the
storage holds a workflow of the same partition with a larger key, the smaller one was written before. If
it is missing, it was removed. The bridge looks at the 100 workflows which started last, and only then
reads the record, so a record written in between is found. No property and no clock is needed.

**Nothing started since, and the workflow is old.** On a quiet cluster there is no larger key. So once
the ten minutes are over, a workflow which started more than a day ago and is still unknown to the storage
counts as gone. When it started is the moment in VanillaBP's row of the start (`TaskDelivery#recordedAt`).

**Everything else waits and blocks as before:**

- Without a row of the start there is no key. Nobody knows then whether the aggregate ever had a
  workflow, and somebody has to look at one which never had.
- A user task counts as gone only by the first rule, on its own key. The age of its workflow says
  nothing about it, because the task may have been created a moment ago. If the storage still holds the
  workflow of the task, the id is wrong, and the entry blocks.

#### What can go wrong

The first rule was never wrong in the measurements below. The second one is wrong if the storage runs
more than a day behind, for example because the exporter stood still over a weekend. Then a change of a
workflow which started before that is dropped, although its record comes later. The cockpit keeps the
older data until the next report about the case. The end of the workflow is reported by a listener and is
not affected. A clock of the application which is a day ahead has the same effect.

A cluster which loses its data, or a storage which is restored from an old backup, makes a workflow look
removed as well. For the change of an aggregate that makes no difference, nobody can read the workflow.

Only a change which needs the storage gets here. Where the row of the start names the version, the change
is reported without the storage (decision 19), also long after the history is gone.

#### What was measured

On 2026-12-30, Camunda 8.10.13 with two partitions, a retention of 20 seconds, and once a relational
database (H2) and once Elasticsearch 8.18.2 as the storage.

|                                                |              H2              |        Elasticsearch         |
|------------------------------------------------|------------------------------|------------------------------|
| history removed after the end                  | 21 s                         | 42.5 s                       |
| quiet cluster, what is left                    | the process definitions only | the process definitions only |
| the same model deployed again                  | no newer key                 | no newer key                 |
| one later workflow in the partition            | recognized after 0.1 s       | recognized after 1.2 s       |
| exporter paused, six new workflows             | none taken as gone           | none taken as gone           |
| exporter catches up on 306 workflows           | 399 checks, none wrong       | 1,512 checks, none wrong     |
| workflows started for a minute without a pause | 55,500 checks, none wrong    | 49,320 checks, none wrong    |

Three shards per index on Elasticsearch, where each shard becomes visible on its own: 80,680 checks
while workflows started and 31,120 while the exporter caught up, none wrong.

The position of the exporter would answer the question on a quiet cluster too. Only the management port
of a broker names it (`/actuator/partitions`), and the client does not reach that port.

The rule for a quiet cluster was tried on 8.10.13 with H2 by `Camunda8RemovedHistoryIT`. It writes an
older moment into the row of the start. Neither rule was run against a cluster of another line.

#### What was weighed and not taken

- A property with the retention of the cluster. Nobody keeps it equal to the setting of the cluster, and
  the client does not tell it.
- A command to the engine, which knows whether a workflow runs. It answers "not found" for an ended
  workflow, whether its history is written or removed. And a read must not write.

#### Where it applies

- `Camunda8RemovedHistory`, `Camunda8WorkflowStartMoments` and `Camunda8CockpitBridge`
- `Camunda8CleanedUpWorkflowTest`, and `Camunda8RemovedHistoryIT` on line 8.10

