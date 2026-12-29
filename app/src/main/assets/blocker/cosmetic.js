"use strict";
browser.runtime.sendMessage("styles").then(config => {
  if (config && top === window) installYineGuard(config);
}).catch(() => {});
