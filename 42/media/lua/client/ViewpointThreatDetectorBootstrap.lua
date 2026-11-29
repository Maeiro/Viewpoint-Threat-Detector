local MOD_ID = "3812396995/ALifeThreatAlert"
local LUA_PATH = "media/lua/client/ALifeThreatAlert.lua"
local clientBootstrap = rawget(_G, "ViewpointThreatDetectorClient")

if type(clientBootstrap) ~= "table" or type(clientBootstrap.markLuaLoaded) ~= "function" then
    return
end

if rawget(_G, "ViewpointThreatDetectorLuaLoaded") then
    clientBootstrap.markLuaLoaded()
    return
end

local function isMultiplayerClient()
    for _, name in ipairs({ "isMultiplayer", "isClient" }) do
        local check = _G[name]
        if type(check) == "function" then
            local ok, value = pcall(check)
            if ok and value == true then return true end
        end
    end
    return false
end

local function loadFromLocalMod()
    if type(getModFileReader) ~= "function" or type(loadstring) ~= "function" then
        return false
    end

    local openOk, reader = pcall(getModFileReader, MOD_ID, LUA_PATH, false)
    if not openOk or not reader then return false end

    local readOk, source = pcall(function()
        local lines = {}
        while true do
            local line = reader:readLine()
            if line == nil then break end
            lines[#lines + 1] = line
        end
        reader:close()
        return table.concat(lines, "\n")
    end)
    if not readOk then
        pcall(function() reader:close() end)
        return false
    end

    local chunk = loadstring(source)
    if not chunk then return false end
    local ok = pcall(chunk)
    return ok
end

if isMultiplayerClient() then
    if not loadFromLocalMod() then return end
else
    local ok = pcall(require, "ALifeThreatAlert")
    if not ok then return end
end

if rawget(_G, "ViewpointThreatDetectorLuaLoaded") then
    clientBootstrap.markLuaLoaded()
end
