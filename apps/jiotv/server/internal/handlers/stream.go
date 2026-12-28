package handlers

import (
	"strings"

	"github.com/gofiber/fiber/v2"
	"github.com/jiotv-go/jiotv_go/v3/pkg/television"
	"github.com/jiotv-go/jiotv_go/v3/pkg/utils"
)

// isNoPlanError reports whether Jio refused a channel because the account has no plan for it.
// That is final: renewing the login or trying again cannot change the answer.
func isNoPlanError(err error) bool {
	if err == nil {
		return false
	}
	text := err.Error()
	return strings.Contains(text, `"code":3012`) || strings.Contains(text, "No eligible plans")
}

// StreamHandler answers the TV screens with what to play for a channel, or why it cannot be played:
//
//	{"url": ..., "license": ..., "hls": ...}   hls is a second stream to try when url fails
//	{"reason": "plan"}                         the account's Jio plan does not include it
//
// "checked" is true when Jio itself said yes or no, rather than the request failing.
//
// ?fresh=1 skips the short cache, for a retry after a stream stopped working.
func StreamHandler(c *fiber.Ctx) error {
	id := c.Params("id")
	quality := c.Query("q", "auto")
	c.Set("Cache-Control", "no-store")

	if isCustomChannel(id) {
		channel, exists := television.GetCustomChannelByID(id)
		if !exists {
			return c.Status(fiber.StatusNotFound).JSON(fiber.Map{"reason": "missing"})
		}
		return c.JSON(fiber.Map{"url": channel.URL})
	}

	hls := utils.BuildHLSPlayURL(quality, id)
	if !EnableDRM {
		return c.JSON(fiber.Map{"url": hls})
	}

	EnsureFreshCredentials()
	if c.Query("fresh") == "1" {
		drmMpdCache.Delete(id + "_" + quality)
	}
	output, err := getDrmMpd(id, quality)
	if err != nil && !isNoPlanError(err) && ForceRefreshCredentials() {
		output, err = getDrmMpd(id, quality)
	}
	if isNoPlanError(err) {
		return c.JSON(fiber.Map{"reason": "plan", "checked": true})
	}
	if err != nil || output == nil || output.PlayUrl == "" {
		return c.JSON(fiber.Map{"url": hls})
	}
	return c.JSON(fiber.Map{"url": output.PlayUrl, "license": output.LicenseUrl, "hls": hls, "checked": true})
}
