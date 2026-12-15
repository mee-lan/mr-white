local records, deadlines = KEYS[1], KEYS[2]
local operation, id, account, login = ARGV[1], ARGV[2], ARGV[3], ARGV[4]
local leaseMillis, cursorMillis = 30000, 5000
local maxPerAccount, maxPerBoard = 4, 32
local rateField = '@rate'

local time = redis.call('TIME')
local now = time[1] * 1000 + math.floor(time[2] / 1000)

-- If Redis lost one key, discard the remaining half rather than expose leases with unknown deadlines.
if redis.call('EXISTS', records, deadlines) == 1 then
    redis.call('DEL', records, deadlines)
end

local function updateRate()
    local count = redis.call('ZCARD', deadlines)
    if count == 0 then
        redis.call('DEL', records)
    elseif count <= 4 then
        redis.call('HSET', records, rateField, 20)
    elseif count >= 6 then
        redis.call('HSET', records, rateField, 10)
    end
end

local expiredLeases = redis.call('ZRANGEBYSCORE', deadlines, '-inf', now)
for _, expired in ipairs(expiredLeases) do
    redis.call('HDEL', records, expired)
    redis.call('ZREM', deadlines, expired)
end
if #expiredLeases > 0 then
    updateRate()
end

local function rate()
    return tonumber(redis.call('HGET', records, rateField)) or 20
end

local function renew(lease)
    redis.call('HSET', records, id, cjson.encode(lease))
    redis.call('ZADD', deadlines, now + leaseMillis, id)
    -- Keep both keys through the last live lease, even if that lease belongs to another tab.
    local lastDeadline = redis.call('ZRANGE', deadlines, -1, -1, 'WITHSCORES')[2]
    redis.call('PEXPIREAT', records, lastDeadline)
    redis.call('PEXPIREAT', deadlines, lastDeadline)
end

local function acquired(status, generation)
    return cjson.encode({status = status, generation = generation or 0})
end

if operation == 'snapshot' then
    local snapshot = {}
    local nextCursorDeadline
    for _, leaseId in ipairs(redis.call('ZRANGE', deadlines, 0, -1)) do
        local lease = cjson.decode(redis.call('HGET', records, leaseId))
        local cursor = cjson.null
        if lease.cursor and lease.cursorDeadline > now then
            cursor = lease.cursor
            nextCursorDeadline = math.min(nextCursorDeadline or lease.cursorDeadline, lease.cursorDeadline)
        end
        snapshot[#snapshot + 1] = {leaseId = leaseId, accountId = lease.accountId,
            generation = lease.generation, cursor = cursor}
    end
    local entries = #snapshot == 0 and '[]' or cjson.encode(snapshot)
    local remaining = nextCursorDeadline and nextCursorDeadline - now or 0
    return '{"cursorHz":' .. rate() .. ',"cursorExpiryInMillis":' .. remaining .. ',"leases":' .. entries .. '}'
end

if operation == 'join' then
    if redis.call('ZCARD', deadlines) >= maxPerBoard then
        return acquired('LIMIT_REACHED')
    end
    local accountLeases = 0
    for _, leaseId in ipairs(redis.call('ZRANGE', deadlines, 0, -1)) do
        if cjson.decode(redis.call('HGET', records, leaseId)).accountId == account then
            accountLeases = accountLeases + 1
        end
    end
    if accountLeases >= maxPerAccount then
        return acquired('LIMIT_REACHED')
    end
    renew({accountId = account, loginSessionId = login, generation = 1, counter = '0'})
    updateRate()
    return acquired('APPLIED', 1)
end

local value = redis.call('HGET', records, id)
local lease = value and cjson.decode(value)
local rejection
if not lease then
    rejection = 'MISSING'
elseif lease.accountId ~= account or lease.loginSessionId ~= login then
    rejection = 'NOT_OWNER'
end
if rejection then
    return operation == 'resume' and acquired(rejection) or rejection
end

if operation == 'resume' then
    lease.generation = lease.generation + 1
    renew(lease)
    return acquired('APPLIED', lease.generation)
end

if lease.generation ~= tonumber(ARGV[5]) then
    return 'STALE_CONNECTION'
end

if operation == 'leave' then
    redis.call('HDEL', records, id)
    redis.call('ZREM', deadlines, id)
    updateRate()
    return 'APPLIED'
end

if operation == 'cursor' then
    local counter, position = ARGV[6], ARGV[7]
    -- Compare canonical decimal strings to preserve the full Java long range.
    if #counter < #lease.counter or (#counter == #lease.counter and counter <= lease.counter) then
        return 'STALE_CURSOR'
    end
    local bucket = position == '' and 'lastClear' or 'lastMove'
    local last = lease[bucket]
    if last and now - last < 1000 / rate() then
        return 'RATE_LIMITED'
    end
    lease[bucket] = now
    lease.counter = counter
    lease.cursor = position ~= '' and cjson.decode(position) or nil
    lease.cursorDeadline = lease.cursor and now + cursorMillis or nil
elseif operation ~= 'heartbeat' then
    return redis.error_reply('Unknown presence lease operation')
end

renew(lease)
return 'APPLIED'
