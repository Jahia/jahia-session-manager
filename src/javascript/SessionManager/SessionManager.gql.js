import {gql} from '@apollo/client';

export const GET_SESSIONS = gql`
    query SessionManagerSessions {
        sessionManager {
            status {
                node
                clusterWide
                distributedSessions
                truncated
            }
            sessions {
                ref
                userKey
                username
                creationTime
                lastAccessTime
                maxInactiveSeconds
                sourceIp
                userAgent
                node
                current
            }
        }
    }
`;

export const TERMINATE_SESSION = gql`
    mutation SessionManagerTerminateSession($ref: String!) {
        sessionManager {
            terminateSession(ref: $ref) {
                status
                count
            }
        }
    }
`;

export const TERMINATE_USER_SESSIONS = gql`
    mutation SessionManagerTerminateUserSessions($userKey: String!) {
        sessionManager {
            terminateUserSessions(userKey: $userKey) {
                status
                count
            }
        }
    }
`;
