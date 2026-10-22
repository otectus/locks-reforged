# data/locks_demo/functions/schedule_reset.mcfunction
# ONE-SHOT: runs locks_demo:reset once, five minutes (300 seconds) from now, and then never again.
# 'replace' cancels a pending run of the same function first, so calling this twice does not stack resets.
schedule function locks_demo:reset 300s replace
