// Older PocketRisu forks call listen(PORT) without a host.
const net = require('node:net');
const original = net.Server.prototype.listen;
net.Server.prototype.listen = function (...args) {
  if (String(args[0]) === process.env.PORT) {
    if (typeof args[1] === 'string') args[1] = process.env.POCKETRISU_HOST;
    else args.splice(1, 0, process.env.POCKETRISU_HOST);
  }
  return original.apply(this, args);
};
