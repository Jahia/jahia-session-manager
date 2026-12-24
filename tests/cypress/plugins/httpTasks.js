// Tasks that send HTTP requests from Node, outside the browser of Cypress.
//
// A test of the session manager needs several sessions of one user at the same time, each with
// its own cookies. The browser of Cypress has one cookie jar, so these tasks hold the cookies of
// each session themselves. They also send headers that a browser does not let a page set, such as
// Origin, for the cross-site tests.
const http = require('node:http');
const https = require('node:https');

/** Sends one request and resolves with the status, the headers and the body. Never follows a redirect. */
const call = (baseUrl, {method = 'GET', path, headers = {}, body}) => new Promise((resolve, reject) => {
    const url = new URL(path, baseUrl);
    const client = url.protocol === 'https:' ? https : http;
    const request = client.request(url, {method, headers}, response => {
        const chunks = [];
        response.on('data', chunk => chunks.push(chunk));
        response.on('end', () => resolve({
            status: response.statusCode,
            headers: response.headers,
            body: Buffer.concat(chunks).toString('utf8')
        }));
    });
    request.setTimeout(30000, () => request.destroy(new Error(`No answer from ${url.pathname} in 30 s`)));
    request.on('error', reject);
    if (body !== undefined) {
        request.write(body);
    }

    request.end();
});

/** Reads the Set-Cookie headers into a Cookie header. A cookie that the server deletes is left out. */
const toCookieHeader = setCookie => {
    const cookies = new Map();
    (setCookie || []).forEach(line => {
        const pair = line.split(';')[0];
        const index = pair.indexOf('=');
        const name = pair.slice(0, index).trim();
        const value = pair.slice(index + 1).trim();
        if (value === '' || /max-age=0/i.test(line)) {
            cookies.delete(name);
        } else {
            cookies.set(name, value);
        }
    });
    return [...cookies].map(([name, value]) => `${name}=${value}`).join('; ');
};

const register = (on, config) => {
    const baseUrl = config.baseUrl || 'http://localhost:8080';

    on('task', {
        /** Signs a user in, and returns the cookies of the new session. */
        async sessionLogin({username, password, rememberMe = false, userAgent = 'cypress-task'}) {
            const form = new URLSearchParams({username, password, restMode: 'true'});
            if (rememberMe) {
                form.set('useCookie', 'on');
            }

            const response = await call(baseUrl, {
                method: 'POST',
                path: '/cms/login',
                headers: {'Content-Type': 'application/x-www-form-urlencoded', 'User-Agent': userAgent},
                body: form.toString()
            });
            return {status: response.status, cookies: toCookieHeader(response.headers['set-cookie'])};
        },

        /**
         * Tells whether the cookies still sign a user in. Jahia answers 401 on /start to the guest
         * user, and another status to a signed-in user.
         */
        async sessionIsSignedIn({cookies, userAgent = 'cypress-task'}) {
            const response = await call(baseUrl, {
                path: '/start',
                headers: {Cookie: cookies, 'User-Agent': userAgent}
            });
            return response.status !== 401;
        },

        /** Posts a GraphQL request with the headers that the test gives, such as a foreign Origin. */
        async rawGraphql({query, cookies = '', origin, contentType = 'application/json'}) {
            const headers = {'Content-Type': contentType};
            if (cookies) {
                headers.Cookie = cookies;
            }

            if (origin) {
                headers.Origin = origin;
            }

            const response = await call(baseUrl, {
                method: 'POST',
                path: '/modules/graphql',
                headers,
                body: JSON.stringify({query})
            });
            return {status: response.status, body: response.body};
        }
    });
};

module.exports = {register, toCookieHeader};
