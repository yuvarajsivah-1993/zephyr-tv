package handlers

import (
	"errors"
	"testing"
)

func TestIsNoPlanError(t *testing.T) {
	refused := errors.New("Request failed with status code: 403\nresponse: {\"code\":3012,\"message\":\"No eligible plans found\"}")
	if !isNoPlanError(refused) {
		t.Error("Jio's no-plan answer should be recognised")
	}
	for _, err := range []error{nil, errors.New("Request failed with status code: 403\nresponse: {\"code\":419}"), errors.New("timeout")} {
		if isNoPlanError(err) {
			t.Errorf("%v is not a no-plan answer", err)
		}
	}
}
