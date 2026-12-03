#!/usr/bin/env node
// Local seed script. Zero dependencies, Node 18+.
// Requires compose or k3d running first (Keycloak plus the edge reachable).
// Env: KEYCLOAK_BASE (default http://localhost:5777/auth, via the gateway), EDGE_BASE (default http://localhost:5777),
//   TLS_INSECURE=1 to skip TLS verification (self-signed Keycloak cert),
//   KEYCLOAK_ADMIN_USER / KEYCLOAK_ADMIN_PASSWORD (default admin/admin),
//   KEYCLOAK_CLIENT_ID / KEYCLOAK_CLIENT_SECRET (default sky-backend/dev-only-change-in-prod),
//   SEED_ALLOW_REMOTE=true to skip the local-host guard (never against production).
import { HERE, KEYCLOAK_BASE, EDGE, CLIENT_ID, CLIENT_SECRET, REALM, failures, load, join, basename, ok, fail, req, tokensFor, userToken } from "./lib/http.mjs";
import { readFileSync, existsSync } from "node:fs";

const INSECURE = process.env.TLS_INSECURE === "1";
const ADMIN_USER = process.env.KEYCLOAK_ADMIN_USER || "admin";
const ADMIN_PASSWORD = process.env.KEYCLOAK_ADMIN_PASSWORD || "admin";

const LOCAL_HOSTS = new Set(["localhost", "127.0.0.1", "::1", "keycloak", "host.docker.internal", "keycloak.test"]);

function bareHost(host) {
  return host.startsWith("[") && host.endsWith("]") ? host.slice(1, -1) : host;
}

function isLocalHost(host) {
  return LOCAL_HOSTS.has(host) || host.endsWith(".localhost") || host.endsWith(".nip.io");
}

function assertLocalKeycloak() {
  if (process.env.SEED_ALLOW_REMOTE === "true") return;
  const allowed = "localhost, 127.0.0.1, ::1, keycloak, host.docker.internal, *.localhost, *.nip.io, keycloak.test";
  let host;
  try {
    host = bareHost(new URL(KEYCLOAK_BASE).hostname.toLowerCase());
  } catch {
    console.error(`SEED REFUSED: KEYCLOAK_BASE is not a valid URL: ${KEYCLOAK_BASE}`);
    console.error(`Allowed hosts: ${allowed}.`);
    console.error("Set SEED_ALLOW_REMOTE=true to override. Do not use the override against production.");
    process.exit(1);
  }
  if (isLocalHost(host)) return;
  console.error(`SEED REFUSED: KEYCLOAK_BASE host "${host}" is not a local host.`);
  console.error("The seed creates demo users with known passwords and enables direct access grants, so it only runs against a local Keycloak.");
  console.error(`Allowed hosts: ${allowed}.`);
  console.error("Set SEED_ALLOW_REMOTE=true to override. Do not use the override against production.");
  process.exit(1);
}

async function adminToken() {
  const r = await req("POST", `${KEYCLOAK_BASE}/realms/master/protocol/openid-connect/token`, {
    form: { grant_type: "password", client_id: "admin-cli", username: ADMIN_USER, password: ADMIN_PASSWORD },
  });
  if (!ok(r.status)) throw new Error(`admin login ${r.status}: ${JSON.stringify(r.data)}`);
  return r.data.access_token;
}

async function ensureClientSecret(at) {
  const found = await req("GET", `${KEYCLOAK_BASE}/admin/realms/${REALM}/clients?clientId=${encodeURIComponent(CLIENT_ID)}`, { token: at });
  if (!ok(found.status) || !Array.isArray(found.data) || found.data.length === 0) {
    return fail(`lookup client ${CLIENT_ID}: ${found.status}`);
  }
  const id = found.data[0]?.id;
  if (!id) return fail(`client id missing for ${CLIENT_ID}`);
  const rep = await req("GET", `${KEYCLOAK_BASE}/admin/realms/${REALM}/clients/${id}`, { token: at });
  if (!ok(rep.status)) return fail(`read client ${CLIENT_ID}: ${rep.status}`);
  const r = await req("PUT", `${KEYCLOAK_BASE}/admin/realms/${REALM}/clients/${id}`, {
    token: at,
    json: { ...rep.data, secret: CLIENT_SECRET, standardFlowEnabled: true, directAccessGrantsEnabled: true },
  });
  if (!ok(r.status)) return fail(`client secret for ${CLIENT_ID}: ${r.status}`);
  console.log(`SET local client secret and direct access grants: ${CLIENT_ID}`);
}

async function ensureRealmRoles(at, userId, u) {
  const roleNames = Array.isArray(u.roles) && u.roles.length > 0 ? u.roles : ["user"];
  for (const roleName of roleNames) {
    const role = await req("GET", `${KEYCLOAK_BASE}/admin/realms/${REALM}/roles/${encodeURIComponent(roleName)}`, { token: at });
    if (!ok(role.status) || !role.data?.id) return fail(`role ${roleName} lookup for ${u.username}: ${role.status}`);
    const mapped = await req("POST", `${KEYCLOAK_BASE}/admin/realms/${REALM}/users/${userId}/role-mappings/realm`, {
      token: at, json: [role.data],
    });
    if (!ok(mapped.status)) return fail(`role ${roleName} for ${u.username}: ${mapped.status}`);
  }
}

async function ensureUser(at, u) {
  const found = await req("GET", `${KEYCLOAK_BASE}/admin/realms/${REALM}/users?username=${encodeURIComponent(u.username)}`, { token: at });
  if (!ok(found.status)) return fail(`lookup user ${u.username}: ${found.status}`);
  if (Array.isArray(found.data) && found.data.length > 0) {
    const id = found.data[0]?.id;
    if (!id) return fail(`user id missing for ${u.username}`);
    const pw = await req("PUT", `${KEYCLOAK_BASE}/admin/realms/${REALM}/users/${id}/reset-password`, {
      token: at, json: { type: "password", value: u.password, temporary: false },
    });
    if (!ok(pw.status)) return fail(`password for ${u.username}: ${pw.status}`);
    await ensureRealmRoles(at, id, u);
    console.log(`UPDATE user: ${u.email}`);
    return found.data[0];
  }
  const created = await req("POST", `${KEYCLOAK_BASE}/admin/realms/${REALM}/users`, {
    token: at,
    json: { username: u.username, email: u.email, firstName: u.firstName, lastName: u.lastName, enabled: true, emailVerified: true },
  });
  if (!ok(created.status)) return fail(`create user ${u.username}: ${created.status} ${JSON.stringify(created.data)}`);
  const again = await req("GET", `${KEYCLOAK_BASE}/admin/realms/${REALM}/users?username=${encodeURIComponent(u.username)}`, { token: at });
  const id = again.data?.[0]?.id;
  if (!id) return fail(`user id missing for ${u.username}`);
  const pw = await req("PUT", `${KEYCLOAK_BASE}/admin/realms/${REALM}/users/${id}/reset-password`, {
    token: at, json: { type: "password", value: u.password, temporary: false },
  });
  if (!ok(pw.status)) return fail(`password for ${u.username}: ${pw.status}`);
  await ensureRealmRoles(at, id, u);
  console.log(`CREATE user: ${u.email}`);
}

async function listAll(path, token) {
  const collected = [];
  for (let page = 0; ; page += 1) {
    const r = await req("GET", `${EDGE}${path}?page=${page}&size=100`, { token });
    if (!ok(r.status)) throw new Error(`list ${path}: ${r.status}`);
    if (Array.isArray(r.data)) return r.data;
    const content = Array.isArray(r.data?.content) ? r.data.content : [];
    collected.push(...content);
    if (r.data?.last === true || content.length === 0) return collected;
    if (typeof r.data?.totalPages === "number" && page + 1 >= r.data.totalPages) return collected;
  }
}
async function listOffers(token) {
  return listAll("/api/v1/offers", token);
}
async function listBookings(token) {
  return listAll("/api/v1/user/bookings", token);
}
async function listSent(token) {
  return listAll("/api/v1/messages/sent", token);
}

function datePlus(offset) {
  const d = new Date();
  d.setDate(d.getDate() + offset);
  return d.toISOString().slice(0, 10);
}

async function main() {
  const users = load("users.json");
  const offers = load("offers.json");
  const bookings = load("bookings.json");
  const messages = load("messages.json");

  const at = await adminToken().catch((e) => { fail(e.message); return null; });
  if (!at) throw new Error("no admin token");
  await ensureClientSecret(at).catch((e) => fail(e.message));
  for (const u of users) await ensureUser(at, u);

  const tokens = {};
  for (const u of users) {
    try { tokens[u.email] = await userToken(u.username, u.password); }
    catch (e) { fail(e.message); }
  }
  if (failures.length > 0) throw new Error("user setup failed");

  const existing = await listOffers(tokens[users[0].email]);
  const byHotel = new Map(existing.map((o) => [o.hotelName, o]));
  const offerIds = {};
  for (const o of offers) {
    if (byHotel.has(o.hotelName)) {
      console.log(`SKIP offer exists: ${o.hotelName}`);
      offerIds[o.slug] = byHotel.get(o.hotelName).id;
      continue;
    }
    const r = await req("POST", `${EDGE}/api/v1/owner/offers`, {
      token: tokens[o.ownerEmail],
      json: { hotelName: o.hotelName, description: o.description, comment: o.comment, price: o.price, roomCapacity: o.roomCapacity, city: o.city, country: o.country, externalPhotoUrl: o.externalPhotoUrl },
    });
    if (r.status === 201) { console.log(`CREATE offer: ${o.hotelName}`); offerIds[o.slug] = r.data.id; }
    else fail(`create offer ${o.hotelName}: ${r.status} ${JSON.stringify(r.data)}`);
  }

  const photoOffers = await listOffers(tokens[users[0].email]);
  const photoByHotel = new Map(photoOffers.map((o) => [o.hotelName, o]));

  for (const o of offers) {
    const offerId = offerIds[o.slug];
    if (!offerId) continue;

    const exteriorPath = join(HERE, "..", "photos", o.photoFile);
    const interiorPath = join(HERE, "..", "photos", o.photoFile2);
    if (!existsSync(exteriorPath)) { fail(`missing photo file: ${o.photoFile}`); continue; }
    if (!existsSync(interiorPath)) { fail(`missing photo file: ${o.photoFile2}`); continue; }

    const token = tokens[o.ownerEmail];
    const gallery = photoByHotel.get(o.hotelName)?.gallery ?? [];
    if (gallery.length >= 2) {
      const mains = gallery.filter((p) => p.main === true);
      const exterior = gallery.find((p) => String(p.url ?? "").includes("exterior"));
      if (mains.length !== 1 || !String(mains[0]?.url ?? "").includes("exterior")) {
        if (exterior) {
          const cover = await req("PUT", `${EDGE}/api/v1/owner/offers/${offerId}/photos/${exterior.id}/cover`, { token });
          if (!ok(cover.status)) fail(`set cover ${o.hotelName}: ${cover.status} ${JSON.stringify(cover.data)}`);
        } else {
          fail(`gallery ${o.hotelName} has ${gallery.length} photos but no exterior`);
        }
      }
      console.log(`SKIP gallery complete: ${o.hotelName} (${gallery.length} photos)`);
      continue;
    }

    const exteriorBytes = readFileSync(exteriorPath);
    const interiorBytes = readFileSync(interiorPath);

    const main = await req("POST", `${EDGE}/api/v1/owner/offers/${offerId}/photo`, {
      token, file: { bytes: exteriorBytes, filename: basename(exteriorPath) },
    });
    if (!ok(main.status)) { fail(`upload main photo ${o.hotelName}: ${main.status} ${JSON.stringify(main.data)}`); continue; }
    console.log(`UPLOAD main photo: ${o.hotelName} ${basename(exteriorPath)}`);

    const exteriorGallery = await req("POST", `${EDGE}/api/v1/owner/offers/${offerId}/photos`, {
      token, file: { bytes: exteriorBytes, filename: basename(exteriorPath) },
    });
    if (!ok(exteriorGallery.status)) { fail(`upload gallery photo ${o.hotelName}: ${exteriorGallery.status} ${JSON.stringify(exteriorGallery.data)}`); continue; }
    console.log(`UPLOAD gallery photo: ${o.hotelName} ${basename(exteriorPath)}`);

    const interiorGallery = await req("POST", `${EDGE}/api/v1/owner/offers/${offerId}/photos`, {
      token, file: { bytes: interiorBytes, filename: basename(interiorPath) },
    });
    if (!ok(interiorGallery.status)) { fail(`upload gallery photo ${o.hotelName}: ${interiorGallery.status} ${JSON.stringify(interiorGallery.data)}`); continue; }
    console.log(`UPLOAD gallery photo: ${o.hotelName} ${basename(interiorPath)}`);

    const current = await listOffers(tokens[users[0].email]);
    const exteriorPhoto = (current.find((x) => x.id === offerId)?.gallery ?? [])
      .find((p) => String(p.url ?? "").includes("exterior"));
    if (!exteriorPhoto) { fail(`gallery ${o.hotelName} has no exterior photo after upload`); continue; }
    const cover = await req("PUT", `${EDGE}/api/v1/owner/offers/${offerId}/photos/${exteriorPhoto.id}/cover`, { token });
    if (!ok(cover.status)) fail(`set cover ${o.hotelName}: ${cover.status} ${JSON.stringify(cover.data)}`);
  }

  for (const b of bookings) {
    const offerId = offerIds[b.offerSlug];
    if (!offerId) { fail(`booking: unknown offer slug ${b.offerSlug}`); continue; }
    const mine = await listBookings(tokens[b.bookerEmail]);
    const date = datePlus(b.dayOffset);
    if (mine.some((x) => String(x.offerId) === String(offerId) && x.bookedDate === date)) {
      console.log(`SKIP booking exists: ${b.bookerEmail} ${b.offerSlug} ${date}`);
      continue;
    }
    const r = await req("POST", `${EDGE}/api/v1/bookings`, { token: tokens[b.bookerEmail], json: { offerId, dateToBook: date } });
    if (r.status === 201) console.log(`CREATE booking: ${b.bookerEmail} ${b.offerSlug} ${date}`);
    else fail(`create booking ${b.bookerEmail} ${b.offerSlug}: ${r.status} ${JSON.stringify(r.data)}`);
  }

  for (const m of messages) {
    const sent = await listSent(tokens[m.senderEmail]);
    if (sent.some((x) => x.receiverEmail === m.receiverEmail && x.text === m.text)) {
      console.log(`SKIP message exists: ${m.senderEmail} -> ${m.receiverEmail}`);
      continue;
    }
    const r = await req("POST", `${EDGE}/api/v1/messages`, { token: tokens[m.senderEmail], json: { receiverEmail: m.receiverEmail, text: m.text } });
    if (r.status === 201) console.log(`CREATE message: ${m.senderEmail} -> ${m.receiverEmail}`);
    else fail(`create message ${m.senderEmail}: ${r.status} ${JSON.stringify(r.data)}`);
  }

  if (failures.length > 0) throw new Error(`${failures.length} failures`);

  const mismatches = [];
  const liveOffers = await listOffers(tokens[users[0].email]).catch(() => null);
  if (!liveOffers) mismatches.push(`offers: unable to list (expected ${offers.length})`);
  else if (liveOffers.length < offers.length) mismatches.push(`offers: found ${liveOffers.length}, expected ${offers.length}`);
  if (liveOffers) {
    for (const o of offers) {
      const live = liveOffers.find((x) => x.hotelName === o.hotelName);
      if (!live) continue;
      const gallery = live.gallery ?? [];
      if (gallery.length < 2) mismatches.push(`${o.hotelName}: gallery ${gallery.length}, expected at least 2`);
      const mains = gallery.filter((p) => p.main === true);
      if (mains.length !== 1) mismatches.push(`${o.hotelName}: ${mains.length} main photos, expected exactly 1`);
      else if (!String(mains[0].url ?? "").includes("exterior")) mismatches.push(`${o.hotelName}: main photo is not the exterior`);
    }
  }
  const expectedBookings = new Map();
  for (const b of bookings) expectedBookings.set(b.bookerEmail, (expectedBookings.get(b.bookerEmail) ?? 0) + 1);
  for (const [email, expected] of expectedBookings) {
    const mine = await listBookings(tokens[email]).catch(() => null);
    if (!mine) mismatches.push(`bookings ${email}: unable to list (expected ${expected})`);
    else if (mine.length < expected) mismatches.push(`bookings ${email}: found ${mine.length}, expected ${expected}`);
  }
  const expectedSent = new Map();
  for (const m of messages) expectedSent.set(m.senderEmail, (expectedSent.get(m.senderEmail) ?? 0) + 1);
  for (const [email, expected] of expectedSent) {
    const sent = await listSent(tokens[email]).catch(() => null);
    if (!sent) mismatches.push(`sent messages ${email}: unable to list (expected ${expected})`);
    else if (sent.length < expected) mismatches.push(`sent messages ${email}: found ${sent.length}, expected ${expected}`);
  }
  if (mismatches.length > 0) {
    for (const m of mismatches) fail(`verify: ${m}`);
    throw new Error(`SEED MISMATCH: ${mismatches.join("; ")}`);
  }
  const galleryPhotoCount = offers.reduce(
    (count, o) => count + (liveOffers.find((x) => x.hotelName === o.hotelName)?.gallery?.length ?? 0), 0);
  console.log(`SEED VERIFIED: ${offers.length} offers, ${galleryPhotoCount} gallery photos, ${bookings.length} bookings, ${messages.length} messages`);
  console.log("SEED OK");
}

assertLocalKeycloak();
main().catch((e) => { console.error(`SEED FAILED: ${e.message}`); process.exit(1); });
