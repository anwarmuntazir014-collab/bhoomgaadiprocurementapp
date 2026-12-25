/**
 * Bhoomgaadi Procurement v3.0 — Google Drive Auto-Sync & Authorized Users Script
 *
 * ONE-TIME UPDATE / SETUP (2 minutes):
 * 1. Go to https://script.google.com and open your existing Bhoomgaadi sync project
 *    (or click "New project").
 * 2. Replace the code with this script.
 * 3. Keep your custom SYNC_SECRET (replace "CHANGE_TO_YOUR_SECRET_KEY" below).
 * 4. Optional: Set DEFAULT_ROOT_FOLDER_ID to your Google Drive folder ID, or leave blank
 *    to auto-use "Bhoomgaadi_Procurement_Sync".
 * 5. Click "Deploy" -> "Manage deployments" -> Edit (pencil) -> Version: "New version" -> "Deploy"
 *    (keeps the exact same Web App URL! If creating fresh: New deployment -> Web app ->
 *     Execute as: Me, Who has access: Anyone).
 * 6. On first run, this script auto-creates TWO Google Sheets inside your root Drive folder:
 *    a) "Bhoomgaadi_Authorized_Users" (tab: Authorized_Users)
 *       Columns: MobileNumber | Name | Role | Password | Active | UpdatedAt
 *       - Role: ADMIN or OFFICER
 *       - Password: at least 6 characters (never returned to the app)
 *       - Active: YES or NO (set NO anytime to block an officer remotely)
 *    b) "Bhoomgaadi_Master_Data" (4 tabs for dropdown lists synced to all devices):
 *       - Items:             ItemName | RatePerKg | Active | DisplayOrder
 *       - Locations_Godowns: LocationName | GodownName | Active
 *       - Geo_Hierarchy:     Block | Cluster | Village
 *       - Bank_Branches:     BankName | BranchName | IFSCCode
 */

const SYNC_SECRET = "CHANGE_TO_YOUR_SECRET_KEY";
const DEFAULT_ROOT_FOLDER_ID = "";
const DEFAULT_ROOT_FOLDER_NAME = "Bhoomgaadi_Procurement_Sync";
const AUTH_SHEET_FILE_NAME = "Bhoomgaadi_Authorized_Users";
const AUTH_TAB_NAME = "Authorized_Users";
const MASTER_SHEET_FILE_NAME = "Bhoomgaadi_Master_Data";
const TAB_ITEMS = "Items";
const TAB_LOCATIONS_GODOWNS = "Locations_Godowns";
const TAB_GEO = "Geo_Hierarchy";
const TAB_BANKS = "Bank_Branches";
const ALLOWED_MIME_TYPES = [
  "application/pdf",
  "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
  "application/octet-stream",
  "text/csv"
];
const MAX_DECODED_BYTES = 20 * 1024 * 1024; // 20 MB

/**
 * RUN THIS ONCE IN THE APPS SCRIPT EDITOR (select "setupSheet" -> click "Run"):
 * Triggers Google's permission popup for Google Sheets and creates the
 * "Bhoomgaadi_Authorized_Users" sheet right inside your Drive root folder.
 */
function setupSheet() {
  const rootFolder = resolveRootFolder("");
  const authSheet = getOrCreateAuthSheet(rootFolder);
  const masterSs = getOrCreateMasterSpreadsheet(rootFolder);
  Logger.log("Ready! Authorized Users Sheet URL: " + authSheet.getParent().getUrl());
  Logger.log("Ready! Master Data Sheet URL: " + masterSs.getUrl());
}

function doPost(e) {
  try {
    if (!SYNC_SECRET || SYNC_SECRET === "CHANGE_TO_YOUR_SECRET_KEY" || SYNC_SECRET.length < 6) {
      return jsonResponse({ ok: false, error: "Please set a custom SYNC_SECRET inside Apps Script first." });
    }
    if (!e || !e.postData || !e.postData.contents) {
      return jsonResponse({ ok: false, error: "Empty request body." });
    }

    const body = JSON.parse(e.postData.contents);
    if (!constantTimeEquals(String(body.secret || ""), SYNC_SECRET)) {
      return jsonResponse({ ok: false, error: "Invalid Sync Secret Key." });
    }

    const rootFolder = resolveRootFolder(String(body.rootFolderId || ""));
    const action = String(body.action || "");

    if (action === "ping") {
      getOrCreateAuthSheet(rootFolder);
      const masterSs = getOrCreateMasterSpreadsheet(rootFolder);
      return jsonResponse({
        ok: true,
        folderId: rootFolder.getId(),
        folderName: rootFolder.getName(),
        authSheetReady: true,
        masterSheetReady: !!masterSs,
        masterSheetUrl: masterSs.getUrl()
      });
    }

    if (action === "auth_login") {
      const mobile = normalizeMobile(String(body.mobileNumber || ""));
      const password = String(body.password || "");
      if (mobile.length !== 10 || password.length < 6) {
        return jsonResponse({ ok: false, error: "Enter valid 10-digit mobile number and password (min 6 chars)." });
      }
      const sheet = getOrCreateAuthSheet(rootFolder);
      const rows = sheet.getDataRange().getValues();
      for (let i = 1; i < rows.length; i++) {
        const rowMobile = normalizeMobile(String(rows[i][0] || ""));
        if (rowMobile === mobile) {
          const name = String(rows[i][1] || "").trim() || mobile;
          const role = String(rows[i][2] || "OFFICER").trim().toUpperCase().indexOf("ADMIN") >= 0 ? "ADMIN" : "OFFICER";
          const storedPassword = String(rows[i][3] || "");
          const active = isTruthyActive(rows[i][4]);
          if (!active) {
            return jsonResponse({ ok: false, error: "This mobile number is deactivated by Admin." });
          }
          if (!storedPassword || !constantTimeEquals(password, storedPassword)) {
            return jsonResponse({ ok: false, error: "Invalid mobile number or password." });
          }
          return jsonResponse({
            ok: true,
            user: {
              mobileNumber: rowMobile,
              name: name,
              role: role,
              active: active
            }
          });
        }
      }
      return jsonResponse({ ok: false, error: "Mobile number is not in the Authorized Users list." });
    }

    if (action === "auth_check") {
      const mobiles = Array.isArray(body.mobileNumbers) ? body.mobileNumbers.map(function (m) { return normalizeMobile(String(m || "")); }) : [];
      const sheet = getOrCreateAuthSheet(rootFolder);
      const rows = sheet.getDataRange().getValues();
      const matched = [];
      for (let i = 1; i < rows.length; i++) {
        const rowMobile = normalizeMobile(String(rows[i][0] || ""));
        if (rowMobile && mobiles.indexOf(rowMobile) >= 0) {
          matched.push({
            mobileNumber: rowMobile,
            name: String(rows[i][1] || "").trim() || rowMobile,
            role: String(rows[i][2] || "OFFICER").trim().toUpperCase().indexOf("ADMIN") >= 0 ? "ADMIN" : "OFFICER",
            active: isTruthyActive(rows[i][4])
          });
        }
      }
      return jsonResponse({ ok: true, users: matched });
    }

    if (action === "auth_upsert") {
      const mobile = normalizeMobile(String(body.mobileNumber || ""));
      const name = String(body.name || "").trim();
      const role = String(body.role || "OFFICER").trim().toUpperCase().indexOf("ADMIN") >= 0 ? "ADMIN" : "OFFICER";
      const password = body.password !== undefined && body.password !== null ? String(body.password) : "";
      const activeStr = body.active === false ? "NO" : "YES";
      const nowStr = Utilities.formatDate(new Date(), Session.getScriptTimeZone() || "Asia/Kolkata", "yyyy-MM-dd HH:mm");

      if (mobile.length !== 10 || !name) {
        return jsonResponse({ ok: false, error: "Valid 10-digit mobile number and name are required." });
      }

      const sheet = getOrCreateAuthSheet(rootFolder);
      const rows = sheet.getDataRange().getValues();
      for (let i = 1; i < rows.length; i++) {
        const rowMobile = normalizeMobile(String(rows[i][0] || ""));
        if (rowMobile === mobile) {
          sheet.getRange(i + 1, 2).setValue(name);
          sheet.getRange(i + 1, 3).setValue(role);
          if (password.length >= 6) {
            sheet.getRange(i + 1, 4).setValue(password);
          }
          sheet.getRange(i + 1, 5).setValue(activeStr);
          sheet.getRange(i + 1, 6).setValue(nowStr);
          return jsonResponse({ ok: true, updated: true });
        }
      }

      if (password.length < 6) {
        return jsonResponse({ ok: false, error: "Password (min 6 chars) is required for a new user." });
      }
      sheet.appendRow(["'" + mobile, name, role, password, activeStr, nowStr]);
      return jsonResponse({ ok: true, created: true });
    }

    if (action === "upload") {
      const fileName = sanitizeName(String(body.fileName || ""));
      const mimeType = String(body.mimeType || "application/octet-stream");
      const base64Data = String(body.base64Data || "");
      const subFolders = Array.isArray(body.subFolders) ? body.subFolders : [];

      if (!fileName) {
        return jsonResponse({ ok: false, error: "Missing fileName." });
      }
      if (ALLOWED_MIME_TYPES.indexOf(mimeType) === -1) {
        return jsonResponse({ ok: false, error: "Unsupported file type: " + mimeType });
      }
      if (!base64Data) {
        return jsonResponse({ ok: false, error: "Missing file content." });
      }

      const decodedBytes = Utilities.base64Decode(base64Data);
      if (decodedBytes.length > MAX_DECODED_BYTES) {
        return jsonResponse({ ok: false, error: "File exceeds 20 MB limit." });
      }

      let targetFolder = rootFolder;
      for (let i = 0; i < subFolders.length; i++) {
        const seg = sanitizeName(String(subFolders[i] || ""));
        if (seg) {
          targetFolder = getOrCreateSubFolder(targetFolder, seg);
        }
      }

      const existing = targetFolder.getFilesByName(fileName);
      while (existing.hasNext()) {
        existing.next().setTrashed(true);
      }

      const blob = Utilities.newBlob(decodedBytes, mimeType, fileName);
      const created = targetFolder.createFile(blob);

      return jsonResponse({
        ok: true,
        fileId: created.getId(),
        fileName: created.getName(),
        folderName: targetFolder.getName()
      });
    }

    if (action === "masters_pull") {
      const masterSs = getOrCreateMasterSpreadsheet(rootFolder);
      const itemsSheet = masterSs.getSheetByName(TAB_ITEMS);
      const locSheet = masterSs.getSheetByName(TAB_LOCATIONS_GODOWNS);
      const geoSheet = masterSs.getSheetByName(TAB_GEO);
      const bankSheet = masterSs.getSheetByName(TAB_BANKS);

      const items = [];
      const itemRows = itemsSheet.getDataRange().getValues();
      for (let i = 1; i < itemRows.length; i++) {
        const name = String(itemRows[i][0] || "").trim();
        const rate = parseFloat(itemRows[i][1]);
        if (!name || isNaN(rate) || rate <= 0) continue;
        const active = String(itemRows[i][2] === undefined ? "YES" : itemRows[i][2]).trim() === ""
          ? true
          : isTruthyActive(itemRows[i][2]);
        const orderVal = parseInt(itemRows[i][3], 10);
        items.push({
          name: name,
          ratePerKg: rate,
          active: active,
          displayOrder: isNaN(orderVal) || orderVal <= 0 ? i : orderVal
        });
      }

      const locationsGodowns = [];
      const locRows = locSheet.getDataRange().getValues();
      for (let i = 1; i < locRows.length; i++) {
        const locationName = String(locRows[i][0] || "").trim();
        if (!locationName) continue;
        const godownName = String(locRows[i][1] || "").trim();
        const active = String(locRows[i][2] === undefined ? "YES" : locRows[i][2]).trim() === ""
          ? true
          : isTruthyActive(locRows[i][2]);
        locationsGodowns.push({
          locationName: locationName,
          godownName: godownName,
          active: active
        });
      }

      const geo = [];
      const geoRows = geoSheet.getDataRange().getValues();
      for (let i = 1; i < geoRows.length; i++) {
        const block = String(geoRows[i][0] || "").trim();
        const cluster = String(geoRows[i][1] || "").trim();
        const village = String(geoRows[i][2] || "").trim();
        if (!block) continue;
        geo.push({
          block: block,
          cluster: cluster,
          village: village
        });
      }

      const bankBranches = [];
      const bankRows = bankSheet.getDataRange().getValues();
      for (let i = 1; i < bankRows.length; i++) {
        const bankName = String(bankRows[i][0] || "").trim();
        const branchName = String(bankRows[i][1] || "").trim();
        const ifscCode = String(bankRows[i][2] || "").trim().toUpperCase().replace(/[^A-Z0-9]/g, "");
        if (!bankName || !branchName || ifscCode.length !== 11) continue;
        bankBranches.push({
          bankName: bankName,
          branchName: branchName,
          ifscCode: ifscCode
        });
      }

      return jsonResponse({
        ok: true,
        sheetName: MASTER_SHEET_FILE_NAME,
        sheetUrl: masterSs.getUrl(),
        items: items,
        locationsGodowns: locationsGodowns,
        geo: geo,
        bankBranches: bankBranches
      });
    }

    if (action === "masters_push") {
      const masterSs = getOrCreateMasterSpreadsheet(rootFolder);
      const items = Array.isArray(body.items) ? body.items : [];
      const locationsGodowns = Array.isArray(body.locationsGodowns) ? body.locationsGodowns : [];
      const geo = Array.isArray(body.geo) ? body.geo : [];
      const bankBranches = Array.isArray(body.bankBranches) ? body.bankBranches : [];

      replaceTabRows(
        masterSs.getSheetByName(TAB_ITEMS),
        ["ItemName", "RatePerKg", "Active", "DisplayOrder"],
        items.map(function (it, idx) {
          return [
            String(it.name || "").trim(),
            Number(it.ratePerKg || 0),
            it.active === false ? "NO" : "YES",
            Number(it.displayOrder || idx + 1)
          ];
        }).filter(function (r) { return r[0] && r[1] > 0; })
      );

      replaceTabRows(
        masterSs.getSheetByName(TAB_LOCATIONS_GODOWNS),
        ["LocationName", "GodownName", "Active"],
        locationsGodowns.map(function (lg) {
          return [
            String(lg.locationName || "").trim(),
            String(lg.godownName || "").trim(),
            lg.active === false ? "NO" : "YES"
          ];
        }).filter(function (r) { return !!r[0]; })
      );

      replaceTabRows(
        masterSs.getSheetByName(TAB_GEO),
        ["Block", "Cluster", "Village"],
        geo.map(function (g) {
          return [
            String(g.block || "").trim(),
            String(g.cluster || "").trim(),
            String(g.village || "").trim()
          ];
        }).filter(function (r) { return !!r[0]; })
      );

      replaceTabRows(
        masterSs.getSheetByName(TAB_BANKS),
        ["BankName", "BranchName", "IFSCCode"],
        bankBranches.map(function (b) {
          return [
            String(b.bankName || "").trim(),
            String(b.branchName || "").trim(),
            String(b.ifscCode || "").trim().toUpperCase()
          ];
        }).filter(function (r) { return r[0] && r[1] && r[2].length === 11; })
      );

      return jsonResponse({
        ok: true,
        sheetName: MASTER_SHEET_FILE_NAME,
        sheetUrl: masterSs.getUrl(),
        uploadedCounts: {
          items: items.length,
          locationsGodowns: locationsGodowns.length,
          geo: geo.length,
          bankBranches: bankBranches.length
        }
      });
    }

    return jsonResponse({ ok: false, error: "Unknown action: " + action });
  } catch (err) {
    return jsonResponse({ ok: false, error: String(err && err.message ? err.message : err) });
  }
}

function getOrCreateAuthSheet(rootFolder) {
  const files = rootFolder.getFilesByName(AUTH_SHEET_FILE_NAME);
  let ss;
  if (files.hasNext()) {
    ss = SpreadsheetApp.openById(files.next().getId());
  } else {
    ss = SpreadsheetApp.create(AUTH_SHEET_FILE_NAME);
    const createdFile = DriveApp.getFileById(ss.getId());
    rootFolder.addFile(createdFile);
    DriveApp.getRootFolder().removeFile(createdFile);
  }
  let sheet = ss.getSheetByName(AUTH_TAB_NAME);
  if (!sheet) {
    sheet = ss.getSheets()[0];
    sheet.setName(AUTH_TAB_NAME);
  }
  if (sheet.getLastRow() === 0) {
    sheet.appendRow(["MobileNumber", "Name", "Role", "Password", "Active", "UpdatedAt"]);
    sheet.getRange("A1:F1").setFontWeight("bold");
    sheet.setFrozenRows(1);
    sheet.getRange("A:A").setNumberFormat("@");
  }
  return sheet;
}

function getOrCreateMasterSpreadsheet(rootFolder) {
  const files = rootFolder.getFilesByName(MASTER_SHEET_FILE_NAME);
  let ss;
  if (files.hasNext()) {
    ss = SpreadsheetApp.openById(files.next().getId());
  } else {
    ss = SpreadsheetApp.create(MASTER_SHEET_FILE_NAME);
    const createdFile = DriveApp.getFileById(ss.getId());
    rootFolder.addFile(createdFile);
    DriveApp.getRootFolder().removeFile(createdFile);
  }
  ensureMasterTab(ss, TAB_ITEMS, ["ItemName", "RatePerKg", "Active", "DisplayOrder"], true);
  ensureMasterTab(ss, TAB_LOCATIONS_GODOWNS, ["LocationName", "GodownName", "Active"], false);
  ensureMasterTab(ss, TAB_GEO, ["Block", "Cluster", "Village"], false);
  ensureMasterTab(ss, TAB_BANKS, ["BankName", "BranchName", "IFSCCode"], false);
  return ss;
}

function ensureMasterTab(ss, tabName, headers, renameDefaultSheet) {
  let sheet = ss.getSheetByName(tabName);
  if (!sheet) {
    if (renameDefaultSheet && ss.getSheets().length === 1 && ss.getSheets()[0].getLastRow() === 0) {
      sheet = ss.getSheets()[0];
      sheet.setName(tabName);
    } else {
      sheet = ss.insertSheet(tabName);
    }
  }
  if (sheet.getLastRow() === 0) {
    sheet.appendRow(headers);
    sheet.getRange(1, 1, 1, headers.length).setFontWeight("bold");
    sheet.setFrozenRows(1);
    if (tabName === TAB_BANKS) {
      sheet.getRange("C:C").setNumberFormat("@");
    }
  }
  return sheet;
}

function replaceTabRows(sheet, headers, rows) {
  sheet.clearContents();
  sheet.appendRow(headers);
  sheet.getRange(1, 1, 1, headers.length).setFontWeight("bold");
  sheet.setFrozenRows(1);
  if (rows.length > 0) {
    sheet.getRange(2, 1, rows.length, headers.length).setValues(rows);
  }
}

function resolveRootFolder(overrideId) {
  const folderId = (overrideId && overrideId.trim()) || (DEFAULT_ROOT_FOLDER_ID && DEFAULT_ROOT_FOLDER_ID.trim());
  if (folderId) {
    return DriveApp.getFolderById(folderId);
  }
  const existing = DriveApp.getFoldersByName(DEFAULT_ROOT_FOLDER_NAME);
  if (existing.hasNext()) {
    return existing.next();
  }
  return DriveApp.createFolder(DEFAULT_ROOT_FOLDER_NAME);
}

function getOrCreateSubFolder(parent, name) {
  const it = parent.getFoldersByName(name);
  if (it.hasNext()) {
    return it.next();
  }
  return parent.createFolder(name);
}

function normalizeMobile(raw) {
  const digits = raw.replace(/\D/g, "");
  return digits.length > 10 ? digits.slice(-10) : digits;
}

function isTruthyActive(value) {
  const s = String(value === undefined || value === null ? "" : value).trim().toUpperCase();
  return s === "YES" || s === "TRUE" || s === "ACTIVE" || s === "1";
}

function sanitizeName(raw) {
  return raw
    .replace(/\.\./g, "")
    .replace(/[\\\/:*?"<>|\r\n]+/g, "_")
    .trim()
    .slice(0, 120);
}

function constantTimeEquals(a, b) {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) {
    diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return diff === 0;
}

function jsonResponse(obj) {
  return ContentService
    .createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}
