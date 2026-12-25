import groovy.json.JsonOutput

// Reads the lines that the module wrote in the Jahia log for the security events of one actor.
// The script changes nothing. Its result holds the last lines only: an event holds the reference
// of a session, and never a session ID. The test gives the name of the actor: see `securityEventsOf`.

String directory = System.getProperty('jahia.log.dir')
File log = directory == null ? null : new File(directory, 'jahia.log')
boolean found = log != null && log.isFile()
List<String> lines = found
        ? log.readLines('UTF-8').findAll { it.contains('_TERMINATED actor="ACTOR_NAME"') }.takeRight(20)
        : []

setResult(JsonOutput.toJson([found: found, lines: lines]))
