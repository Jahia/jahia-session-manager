import {describe, expect, test} from 'vitest';
import en from '../../main/resources/javascript/locales/en.json';
import fr from '../../main/resources/javascript/locales/fr.json';

// The i18next that the app-shell provides reads the plural of a key, and its version changes
// with the app-shell: app-shell 4 reads "key" and "key_plural", app-shell 5 reads "key_one" and
// "key_other". A locale file needs the four keys, or one of the two shows the name of the key.
const flatten = (node, prefix = '') => Object.entries(node).reduce((keys, [name, value]) => (
    typeof value === 'string' ?
        {...keys, [prefix + name]: value} :
        {...keys, ...flatten(value, `${prefix}${name}.`)}
), {});

const pluralBases = keys => [...new Set(Object.keys(keys)
    .filter(key => /_(one|other|plural)$/.test(key))
    .map(key => key.replace(/_(one|other|plural)$/, '')))];

describe.each([['en', en], ['fr', fr]])('plural keys of the %s locale', (_language, locale) => {
    const keys = flatten(locale);

    test('has at least one plural key to check', () => {
        expect(pluralBases(keys).length).toBeGreaterThan(0);
    });

    test.each(pluralBases(keys))('"%s" has the keys of app-shell 4 and of app-shell 5', base => {
        expect(keys).toHaveProperty([base]);
        expect(keys).toHaveProperty([`${base}_plural`]);
        expect(keys).toHaveProperty([`${base}_one`]);
        expect(keys).toHaveProperty([`${base}_other`]);
    });

    test.each(pluralBases(keys))('"%s" has the same text in both forms', base => {
        expect(keys[base]).toBe(keys[`${base}_one`]);
        expect(keys[`${base}_plural`]).toBe(keys[`${base}_other`]);
    });
});

describe('the two locales', () => {
    test('have the same keys', () => {
        expect(Object.keys(flatten(fr)).sort()).toEqual(Object.keys(flatten(en)).sort());
    });
});
