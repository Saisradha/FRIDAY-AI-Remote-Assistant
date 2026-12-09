'use strict';

const fs = require('node:fs');
const net = require('node:net');
const os = require('node:os');
const path = require('node:path');
const { execFile } = require('node:child_process');

function meshAddress(ip) {
  if (!net.isIPv4(ip)) return false;
  const [first, second] = ip.split('.').map(Number);
  return first === 100 && second >= 64 && second <= 127;
}

function installedCli() {
  if (process.platform !== 'win32') throw new Error('Private mesh mode requires Windows.');
  const roots = [process.env.ProgramW6432, process.env.ProgramFiles, process.env['ProgramFiles(x86)']];
  const cli = roots.filter(Boolean)
    .filter(root => path.isAbsolute(root))
    .map(root => path.join(root, 'Tailscale', 'tailscale.exe'))
    .find(candidate => fs.existsSync(candidate));
  if (!cli) throw new Error('Install and sign in to Tailscale on Windows and Android before starting Remote mode.');
  return cli;
}

async function readStatus() {
  const cli = installedCli();
  try {
    const stdout = await new Promise((resolve, reject) => execFile(cli, ['status', '--json'], {
      windowsHide: true, timeout: 4000, maxBuffer: 4 * 1024 * 1024,
    }, (err, data) => err ? reject(err) : resolve(data)));
    return JSON.parse(stdout.replace(/^\uFEFF/, ''));
  } catch {
    throw new Error('Could not verify Tailscale. Check that it is running and signed in on Windows.');
  }
}

function validateMesh(status, adapters, host, peer, requireOnline = true) {
  if (!meshAddress(host) || !meshAddress(peer) || host === peer)
    throw new Error('Enter different valid Tailscale IPv4 addresses for your laptop and Android phone.');
  const self = status?.Self;
  const hasAssignedIp = (node, ip) => Array.isArray(node?.TailscaleIPs) && node.TailscaleIPs.includes(ip);
  const adapterMatches = Object.entries(adapters || {}).some(([name, entries]) =>
    /^Tailscale(?:$|[\s-])/i.test(name) && Array.isArray(entries) &&
    entries.some(entry => !entry.internal && entry.family === 'IPv4' && entry.address === host));
  if (status?.BackendState !== 'Running' || !hasAssignedIp(self, host) || !adapterMatches ||
      self.Expired === true || (Array.isArray(self.Tags) && self.Tags.length > 0) || typeof self.ID !== 'string' || !self.ID || !Number.isSafeInteger(self.UserID) || self.UserID <= 0)
    throw new Error('Select the active Tailscale IPv4 address assigned to this laptop.');
  const peers = Object.values(status.Peer || {}).filter(node => hasAssignedIp(node, peer));
  const phone = peers[0];
  if (peers.length !== 1 || (requireOnline && phone.Online !== true) || phone.Expired === true ||
      phone.UserID !== self.UserID || phone.ShareeNode === true || (phone.AltSharerUserID ?? 0) !== 0 || typeof phone.ID !== 'string' || !phone.ID || phone.ID === self.ID ||
      typeof phone.OS !== 'string' || phone.OS.toLowerCase() !== 'android' ||
      (Array.isArray(phone.Tags) && phone.Tags.length > 0))
    throw new Error('The selected phone must be online in Tailscale, on Android, and owned by the same Tailscale account.');
  return { hostId: self.ID, peerId: phone.ID, owner: self.UserID };
}

async function openMesh(host, peer, { status = readStatus, interfaces = os.networkInterfaces, requireOnline=true } = {}) {
  const initial=await status();
  const identity=validateMesh(initial,interfaces(),host,peer,requireOnline);
  const initiallyOnline=Object.values(initial.Peer||{}).some(node=>node?.ID===identity.peerId&&node?.Online===true);
  // The listen address fixes the local adapter. The exact peer address and device
  // identity are verified separately from FRIDAY’s own pinned TLS bearer session.
  let active = true;
  let checkedUntil = Date.now() + 15000;
  return {
    identity:Object.freeze({host,peer,...identity}),
    initiallyOnline,
    permits(address) { return active && Date.now() <= checkedUntil && address === peer; },
    async refresh() {
      if (!active) return false;
      try {
        const next = validateMesh(await status(), interfaces(), host, peer, false);
        if (next.hostId !== identity.hostId || next.peerId !== identity.peerId || next.owner !== identity.owner) {
          active = false;
          return false;
        }
        if (active) checkedUntil = Date.now() + 15000;
        return active;
      } catch { active = false; return false; }
    },
    close() { active = false; },
  };
}

module.exports = { meshAddress, validateMesh, openMesh };
