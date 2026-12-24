import { $, api, brand, html, telLink } from './common.js';
const site = await api('/api/site').catch(() => null);
brand(site);
if (site?.phone) $('#contact').innerHTML = html`לכל פנייה: ${telLink(site.phone)}`;
