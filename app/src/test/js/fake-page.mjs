import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';

/** The page as the TV sends it in English: its texts without their brackets, and a Java string's doubled backslashes single. */
export const page = readFileSync(new URL('../../main/java/app/worldtv/CompanionPage.java', import.meta.url), 'utf8')
    .replace(/\{\{(.+?)\}\}/g, '$1').replaceAll('PAGE_LANG', 'en').replaceAll('\\\\', '\\');
export const script = page.split('<script>')[1].split('</script>')[0];

/** The first element of this class in e or under it. */
export const find = (e, cls) => e.className === cls ? e : e.children.filter(c => typeof c !== 'string').map(c => find(c, cls)).find(Boolean);

/** Lets what was started (fetches, their answers, what is drawn from them) run to its end. */
export async function settled() {
    for (let i = 0; i < 20; i++) await new Promise(done => setImmediate(done));
}

/**
 * Just enough of a browser for the companion website's script to run in and draw into: elements keep their
 * children, and the page says how often it was scrolled.
 *
 * @param fetch what the TV answers; by default it never does
 * @param hash  the part of the address that says which section is open
 * @returns the script's globals (its functions), the document, an element by its id ($) and what was scrolled (log)
 */
export function fakePage({fetch = () => new Promise(() => {}), hash = ''} = {}) {
    const log = {scrolledToTop: 0, broughtIntoView: 0, reloaded: 0}, byId = {};
    const matches = (e, selector) => selector.startsWith('.') ? e.classList.contains(selector.slice(1))
        : selector === '[data-id]' ? 'id' in e.dataset : e.tag === selector;
    function element(tag) {
        const e = {tag, tagName: tag.toUpperCase(), children: [], parent: null, style: {}, attributes: {}, dataset: {}, className: '',
            emptied: 0, offsetHeight: 0,
            appendChild(kid) {
                if (typeof kid !== 'string') {
                    kid.remove();
                    kid.parent = this;
                }
                this.children.push(kid);
                return kid;
            },
            append(...kids) { for (const kid of kids) this.appendChild(kid); },
            replaceChildren(...kids) {
                this.children = [];
                this.append(...kids.filter(kid => kid !== ''));
            },
            remove() {
                if (!this.parent) return;
                this.parent.children = this.parent.children.filter(c => c !== this);
                this.parent = null;
            },
            replaceWith(other) {
                other.remove();
                this.parent.children[this.parent.children.indexOf(this)] = other;
                other.parent = this.parent;
                this.parent = null;
            },
            setAttribute(k, v) { this.attributes[k] = v; },
            removeAttribute(k) { delete this.attributes[k]; },
            classList: {
                contains: cls => e.className.split(' ').includes(cls),
                toggle(cls, on) { e.className = [...e.className.split(' ').filter(c => c && c !== cls), ...(on ? [cls] : [])].join(' '); },
                add(cls) { this.toggle(cls, true); },
                remove(cls) { this.toggle(cls, false); }
            },
            contains(other) {
                for (let at = other; at; at = at.parent) if (at === this) return true;
                return false;
            },
            /** Every element under this one, in the order of the page. */
            all() { return this.children.filter(c => typeof c !== 'string').flatMap(c => [c, ...c.all()]); },
            querySelectorAll(selector) { return this.all().filter(c => matches(c, selector)); },
            querySelector(selector) { return this.querySelectorAll(selector)[0] ?? null; },
            focus() { document.activeElement = this; },
            scrollIntoView() { log.broughtIntoView++; },
            get textContent() { return this.children.map(c => typeof c === 'string' ? c : c.textContent).join(''); },
            set textContent(text) {
                if (this.children.some(c => typeof c !== 'string')) this.emptied++;
                for (const c of this.children) if (typeof c !== 'string') c.parent = null;
                this.children = text === '' ? [] : [String(text)];
            },
            get hash() { return (this.href || '').includes('#') ? this.href.slice(this.href.indexOf('#')) : ''; },
            get selectedOptions() { return this.children.filter(c => c.value === this.value); }};
        return e;
    }
    const body = element('body');
    const document = {createElement: element, createElementNS: (ns, tag) => element(tag), querySelectorAll: () => [],
        querySelector: () => ({value: 'tv'}), addEventListener() {}, body, activeElement: body, hidden: false,
        getElementById: id => byId[id] ??= element('div')};
    const globals = {document, fetch, location: {hash, reload() { log.reloaded++; }}, confirm: () => true,
        window: {addEventListener() {}, scrollTo() { log.scrolledToTop++; }},
        Blob, MAX_BYTES: 1e6, CODE_DIGITS: 6, ICON_TABLE: {'📺': ''}, // with none, every text would be cut into letters
        setInterval(tick) { log.tick = tick; }, setTimeout, clearTimeout, AbortController};
    runInNewContext(script, globals); // includes the first poll
    return {globals, document, log, $: document.getElementById};
}
