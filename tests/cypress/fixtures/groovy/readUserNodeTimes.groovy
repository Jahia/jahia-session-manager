import groovy.json.JsonOutput
import org.jahia.services.content.JCRCallback
import org.jahia.services.content.JCRSessionWrapper
import org.jahia.services.content.JCRTemplate
import org.jahia.services.usermanager.JahiaUserManagerService

// Reads two times of the node of one user, in the default and in the live workspace:
//   invalidateSessionTime  Jahia refuses a session of the user that started before this time
//   lastPublished          the last time that Jahia published the user node
// The script reads in a system session and changes nothing. Its result holds these times only,
// in milliseconds, or "missing". The test gives the name of the user: see `userNodeTimesOf`.

def timeOf = { node, String property, Closure<Long> read ->
    node.hasProperty(property) ? Long.toString(read(node.getProperty(property))) : 'missing'
}

def readTimes = { JCRSessionWrapper session ->
    String path = JahiaUserManagerService.getInstance().getUserPath('USER_NAME')
    if (path == null || !session.nodeExists(path)) {
        return [invalidateSessionTime: 'missing', lastPublished: 'missing']
    }
    def user = session.getNode(path)
    return [
        invalidateSessionTime: timeOf(user, 'j:invalidateSessionTime') { it.getLong() },
        lastPublished        : timeOf(user, 'j:lastPublished') { it.getDate().getTimeInMillis() }
    ]
}

def timesIn = { String workspace ->
    JCRTemplate.getInstance().doExecuteWithSystemSessionAsUser(null, workspace, null, readTimes as JCRCallback)
}

setResult(JsonOutput.toJson(['default': timesIn('default'), 'live': timesIn('live')]))
