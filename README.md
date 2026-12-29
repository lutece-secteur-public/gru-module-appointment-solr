# gru-module-appointment-solr
Module for the indexation of the appointments

## Update of the index after an outage

Each change of an appointment, of a slot or of a form is recorded in the queue of the indexing before the call to Solr, and removed from it once Solr has taken it. While Solr does not answer, the events only fill the queue: they do not wait for Solr.

The daemon `appointmentSolrReplay` does the pending updates as soon as Solr answers again, and at each of its runs. A change made before this version, or lost for another reason, needs a full indexing.

| Property| Description| Default Value|
|-----------------|-----------------|-----------------|
|  `daemon.appointmentSolrReplay.interval` | Seconds between two runs of the daemon| 300|
|  `daemon.appointmentSolrReplay.onstartup` | Start the daemon with the site (1) or not (0)| 1|

On a site with several instances, the daemon may run on each of them: an update reads the current data of the appointment again, so doing it twice gives the same index.
